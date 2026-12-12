package com.investary.research.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

/**
 * API views of brokerage stock recommendations extracted from emails. The rating and text are the brokerage's statement,
 * copied verbatim; never Investary advice. No storage keys or paths.
 */
public final class RecommendationViews {

    private RecommendationViews() {
    }

    /**
     * One recommendation as stated in one email.
     *
     * @param rating       the brokerage's rating exactly as written (e.g. "Chờ mua"); never normalised
     * @param translations translations the source itself published ({@code structuredData.translations}), or null
     */
    public record RecommendationEntry(UUID itemId, UUID sourceMessageId, Instant publishedAt, String rating, String content,
                                      String language, JsonNode translations) {
    }

    /** A library PDF from the same brokerage about the ticker. */
    public record TickerDocument(UUID id, String originalFilename, LocalDate publishedOn, Instant uploadedAt) {
    }

    /**
     * @param current   the latest recommendation is inside the window
     * @param history   every recommendation for the ticker, newest first (the first one is {@code latest})
     * @param documents the brokerage's PDFs about the ticker, newest first, capped
     */
    public record TickerRecommendation(String ticker, RecommendationEntry latest, boolean current,
                                       List<RecommendationEntry> history, List<TickerDocument> documents) {
    }

    /**
     * @param asOf       the instant the window is measured from
     * @param windowDays a ticker is current when its latest recommendation is at most this many days old
     * @param tickers    current tickers first, then newest first
     */
    public record RecommendationOverview(String brokerage, Instant asOf, int windowDays, List<TickerRecommendation> tickers) {
    }
}
