package com.investary.research.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.investary.document.application.DocumentService;
import com.investary.document.domain.Document;
import com.investary.document.domain.ReportType;
import com.investary.research.application.RecommendationViews.RecommendationOverview;
import com.investary.research.application.RecommendationViews.TickerRecommendation;
import com.investary.research.extraction.ResearchItem;
import com.investary.research.extraction.ResearchItemRepository;
import com.investary.research.extraction.ResearchItemType;

import tools.jackson.databind.json.JsonMapper;

class RecommendationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T03:00:00Z");
    private static final Duration WINDOW = Duration.ofDays(30);

    private final ResearchItemRepository items = mock(ResearchItemRepository.class);
    private final DocumentService documents = mock(DocumentService.class);
    private final RecommendationService service = new RecommendationService(items, documents, JsonMapper.builder().build(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void groupsByTickerWithLatestFirstAndCurrentTickersFirst() {
        given(List.of(
                item("AAA", "Chờ mua", NOW.minus(Duration.ofDays(40)), null),
                item("BBB", "Nắm giữ", NOW.minus(Duration.ofDays(2)), null),
                item("AAA", "Mua", NOW.minus(Duration.ofDays(5)), null),
                item("CCC", "Theo dõi", NOW.minus(Duration.ofDays(31)), null)));

        RecommendationOverview overview = service.overview("TCBS", WINDOW);

        assertThat(overview.brokerage()).isEqualTo("TCBS");
        assertThat(overview.asOf()).isEqualTo(NOW);
        assertThat(overview.windowDays()).isEqualTo(30);
        assertThat(overview.tickers()).extracting(TickerRecommendation::ticker).containsExactly("BBB", "AAA", "CCC");
        assertThat(overview.tickers()).extracting(TickerRecommendation::current).containsExactly(true, true, false);

        TickerRecommendation aaa = overview.tickers().get(1);
        assertThat(aaa.latest().rating()).isEqualTo("Mua");
        assertThat(aaa.history()).extracting(e -> e.rating()).containsExactly("Mua", "Chờ mua");
    }

    @Test
    void ratingIsCopiedVerbatimAndFallsBackToTheTitle() {
        given(List.of(
                item("AAA", "  Chờ mua ", NOW, null),
                new ResearchItem(UUID.randomUUID(), ResearchItemType.STOCK_RECOMMENDATION, "BBB", "TCBS", NOW.minusSeconds(60),
                        "BBB - Awaiting Buy", "BBB - Awaiting Buy - text of the source.", "{}", "RULES_V1", "s1", "en", NOW)));

        RecommendationOverview overview = service.overview("TCBS", WINDOW);

        assertThat(overview.tickers()).extracting(t -> t.latest().rating()).containsExactly("Chờ mua", "Awaiting Buy");
    }

    @Test
    void keepsSourcePublishedTranslations() {
        given(List.of(item("AAA", "Chờ mua", NOW,
                "\"translations\":{\"en\":{\"content\":\"AAA - Awaiting Buy - text\",\"sourceRecommendation\":\"Awaiting Buy\"}}")));

        TickerRecommendation aaa = service.overview("TCBS", WINDOW).tickers().getFirst();

        assertThat(aaa.latest().translations().get("en").get("sourceRecommendation").asString()).isEqualTo("Awaiting Buy");
        assertThat(aaa.latest().language()).isEqualTo("vi");
    }

    @Test
    void attachesTheNewestPdfsOfTheTickerCapped() {
        given(List.of(item("AAA", "Chờ mua", NOW, null)));
        List<Document> pdfs = new ArrayList<>();
        IntStream.range(0, 7).forEach(i -> pdfs.add(pdf("AAA", LocalDate.of(2026, 11, 1 + i))));
        pdfs.add(pdf("aaa", null));
        when(documents.findByTickers(anyCollection(), eq("TCBS"))).thenReturn(pdfs);

        TickerRecommendation aaa = service.overview("TCBS", WINDOW).tickers().getFirst();

        assertThat(aaa.documents()).hasSize(RecommendationService.MAX_DOCUMENTS);
        assertThat(aaa.documents().getFirst().publishedOn()).isEqualTo(LocalDate.of(2026, 11, 7));
        assertThat(aaa.documents()).allSatisfy(d -> assertThat(d.originalFilename()).isEqualTo("AAA.pdf"));
    }

    @Test
    void emptyWhenThereAreNoRecommendations() {
        given(List.of());

        RecommendationOverview overview = service.overview("TCBS", WINDOW);

        assertThat(overview.tickers()).isEmpty();
        verify(documents, never()).findByTickers(any(), any());
    }

    private void given(List<ResearchItem> found) {
        when(items.findByItemTypeAndBrokerageIgnoreCase(ResearchItemType.STOCK_RECOMMENDATION, "TCBS")).thenReturn(found);
    }

    private static ResearchItem item(String ticker, String rating, Instant publishedAt, String extraJson) {
        String data = "{\"ticker\":\"" + ticker + "\",\"sourceRecommendation\":\"" + rating + "\""
                + (extraJson == null ? "" : "," + extraJson) + "}";
        return new ResearchItem(UUID.randomUUID(), ResearchItemType.STOCK_RECOMMENDATION, ticker, "TCBS", publishedAt,
                ticker + " - " + rating.strip(), ticker + " - " + rating.strip() + " - synthetic source text.", data, "RULES_V1",
                "section 1", "vi", publishedAt);
    }

    private static Document pdf(String ticker, LocalDate publishedOn) {
        return new Document(ticker.toUpperCase() + ".pdf", "key", 1, "application/pdf", UUID.randomUUID().toString(), "TCBS",
                ReportType.STOCK_ANALYSIS, ticker, publishedOn, NOW);
    }
}
