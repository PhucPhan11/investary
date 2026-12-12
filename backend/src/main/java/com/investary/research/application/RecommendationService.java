package com.investary.research.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.investary.document.application.DocumentService;
import com.investary.document.domain.Document;
import com.investary.research.application.RecommendationViews.RecommendationEntry;
import com.investary.research.application.RecommendationViews.RecommendationOverview;
import com.investary.research.application.RecommendationViews.TickerDocument;
import com.investary.research.application.RecommendationViews.TickerRecommendation;
import com.investary.research.extraction.ResearchItem;
import com.investary.research.extraction.ResearchItemRepository;
import com.investary.research.extraction.ResearchItemType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A brokerage's stock recommendations, as extracted deterministically from its emails ({@code STOCK_RECOMMENDATION}
 * research items), grouped by ticker. The rating and text are copied from the source and never normalised, scored or
 * presented as Investary advice. No model call.
 */
@Service
@Transactional(readOnly = true)
public class RecommendationService {

    /** PDFs listed per ticker. */
    static final int MAX_DOCUMENTS = 5;

    private static final Comparator<Instant> NEWEST_FIRST = Comparator.nullsLast(Comparator.<Instant>reverseOrder());
    private static final Comparator<ResearchItem> ITEM_ORDER = Comparator
            .comparing(ResearchItem::getPublishedAt, NEWEST_FIRST)
            .thenComparing(ResearchItem::getCreatedAt, NEWEST_FIRST)
            .thenComparing(ResearchItem::getSourceLocation, Comparator.nullsLast(Comparator.naturalOrder()));

    private final ResearchItemRepository items;
    private final DocumentService documents;
    private final JsonMapper json;
    private final Clock clock;

    public RecommendationService(ResearchItemRepository items, DocumentService documents, JsonMapper json, Clock clock) {
        this.items = items;
        this.documents = documents;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param window a ticker is current when its newest recommendation was published at most this long ago
     */
    public RecommendationOverview overview(String brokerage, Duration window) {
        Instant asOf = clock.instant();
        Instant cutoff = asOf.minus(window);
        int windowDays = (int) window.toDays();

        Map<String, List<ResearchItem>> byTicker = items
                .findByItemTypeAndBrokerageIgnoreCase(ResearchItemType.STOCK_RECOMMENDATION, brokerage.strip()).stream()
                .filter(item -> item.getTicker() != null && !item.getTicker().isBlank())
                .sorted(ITEM_ORDER)
                .collect(Collectors.groupingBy(item -> item.getTicker().strip().toUpperCase(Locale.ROOT),
                        LinkedHashMap::new, Collectors.toList()));

        Map<String, List<TickerDocument>> documentsByTicker = documentsByTicker(byTicker.keySet(), brokerage);

        List<TickerRecommendation> tickers = new ArrayList<>();
        byTicker.forEach((ticker, found) -> {
            List<RecommendationEntry> history = found.stream().map(this::entry).toList();
            RecommendationEntry latest = history.getFirst();
            boolean current = latest.publishedAt() != null && !latest.publishedAt().isBefore(cutoff);
            tickers.add(new TickerRecommendation(ticker, latest, current, history,
                    documentsByTicker.getOrDefault(ticker, List.of())));
        });
        tickers.sort(Comparator.comparing(TickerRecommendation::current).reversed()
                .thenComparing(t -> t.latest().publishedAt(), NEWEST_FIRST)
                .thenComparing(TickerRecommendation::ticker));
        return new RecommendationOverview(brokerage.strip(), asOf, windowDays, List.copyOf(tickers));
    }

    private Map<String, List<TickerDocument>> documentsByTicker(Set<String> tickers, String brokerage) {
        if (tickers.isEmpty()) {
            return Map.of();
        }
        Comparator<Document> newest = Comparator
                .comparing(Document::getPublishedOn, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Document::getUploadedAt, NEWEST_FIRST);
        return documents.findByTickers(tickers, brokerage).stream()
                .filter(d -> d.getTicker() != null)
                .sorted(newest)
                .collect(Collectors.groupingBy(d -> d.getTicker().strip().toUpperCase(Locale.ROOT),
                        Collectors.collectingAndThen(Collectors.toList(), list -> list.stream()
                                .limit(MAX_DOCUMENTS)
                                .map(d -> new TickerDocument(d.getId(), d.getOriginalFilename(), d.getPublishedOn(), d.getUploadedAt()))
                                .toList())));
    }

    private RecommendationEntry entry(ResearchItem item) {
        JsonNode data = item.getStructuredData() == null ? null : json.readTree(item.getStructuredData());
        JsonNode translations = data == null ? null : data.get("translations");
        return new RecommendationEntry(item.getId(), item.getSourceMessageId(), item.getPublishedAt(), rating(item, data),
                item.getContent(), item.getLanguage(),
                translations == null || translations.isNull() || !translations.isObject() ? null : translations);
    }

    /** The rating exactly as the source wrote it; from the structured data, else from the title "TICKER - rating". */
    static String rating(ResearchItem item, JsonNode data) {
        JsonNode stated = data == null ? null : data.get("sourceRecommendation");
        if (stated != null && stated.isString() && !stated.asString().isBlank()) {
            return stated.asString().strip();
        }
        String title = item.getTitle();
        String prefix = item.getTicker() + " - ";
        if (title != null && title.startsWith(prefix) && title.length() > prefix.length()) {
            return title.substring(prefix.length()).strip();
        }
        return null;
    }
}
