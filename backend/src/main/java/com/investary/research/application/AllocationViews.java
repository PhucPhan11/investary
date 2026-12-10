package com.investary.research.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * API views of brokerage cash / stock allocation recommendations. They are the brokerage's statements, copied from its
 * report; never Investary advice. No storage keys or paths.
 */
public final class AllocationViews {

    private AllocationViews() {
    }

    /** Where a week's range comes from. */
    public enum Basis {
        /** The weekly report of that date. */
        REPORT,
        /** The history chart printed in a later report (the report of that week is not in the library). */
        CHART
    }

    /** One weekly report, as printed. */
    public record RecommendationView(UUID documentId, String brokerage, LocalDate reportDate, String stance, String summary,
                                     int stockMin, int stockMax, int cashMin, int cashMax, BigDecimal vnindexClose,
                                     BigDecimal vnindexWeekPct, BigDecimal rsi14) {
    }

    /**
     * One week of the merged timeline.
     *
     * @param sourceDocumentId the report the values were read from
     * @param sourceReportDate that report's date (for CHART, a later week)
     * @param stance           the report's stance; null for CHART weeks
     * @param chartDiffers     a later report's chart shows a different range for this REPORT week
     */
    public record WeekView(LocalDate week, int stockMin, int stockMax, int cashMin, int cashMax, Basis basis, UUID sourceDocumentId,
                           LocalDate sourceReportDate, String stance, boolean chartDiffers) {
    }

    /**
     * @param brokerage the brokerage shown (the one asked for, or the brokerage of the newest report)
     * @param latest    the newest report, or null when there is none
     * @param weeks     merged timeline, newest first
     */
    public record AllocationOverview(String brokerage, RecommendationView latest, List<WeekView> weeks, int reportCount) {
    }

    /** Result of scanning the library again. */
    public record RescanResult(int scanned, int found, int unparsed) {
    }
}
