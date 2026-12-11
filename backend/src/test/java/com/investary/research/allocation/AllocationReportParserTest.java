package com.investary.research.allocation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.investary.research.allocation.AllocationReportParser.AllocationReport;
import com.investary.research.allocation.AllocationReportParser.HistoryPoint;
import com.investary.research.allocation.AllocationReportParser.NotAllocation;
import com.investary.research.allocation.AllocationReportParser.ParseResult;
import com.investary.research.allocation.AllocationReportParser.Parsed;
import com.investary.research.allocation.AllocationReportParser.Range;
import com.investary.research.allocation.AllocationReportParser.Unparsed;

/** Synthetic page layouts modelled on the TCBS weekly allocation report (no real report is committed). */
class AllocationReportParserTest {

    @Test
    void readsTheLabelledSplitStanceSummaryIndexLineAndChart() {
        AllocationReport report = parsed(Page.standard().build());

        assertThat(report.reportDate()).isEqualTo(LocalDate.of(2025, 1, 10));
        assertThat(report.stance()).isEqualTo("GIẢM TỶ TRỌNG CỔ PHIẾU");
        assertThat(report.summary()).isEqualTo("Thị trường biến động mạnh, ưu tiên giữ tiền mặt.");
        assertThat(report.stock()).isEqualTo(new Range(40, 50));
        assertThat(report.cash()).isEqualTo(new Range(50, 60));
        assertThat(report.vnindexClose()).isEqualByComparingTo("1250.40");
        assertThat(report.vnindexWeekPct()).isEqualByComparingTo("-1.25");
        assertThat(report.rsi14()).isEqualByComparingTo("38.5");
        // Labels in December belong to the year before the January report.
        assertThat(report.history()).containsExactly(
                new HistoryPoint(LocalDate.of(2024, 12, 20), new Range(60, 70)),
                new HistoryPoint(LocalDate.of(2024, 12, 27), new Range(50, 60)),
                new HistoryPoint(LocalDate.of(2025, 1, 3), new Range(50, 60)),
                new HistoryPoint(LocalDate.of(2025, 1, 10), new Range(40, 50)));
    }

    @Test
    void acceptsTheHeadlineFormWhenThereAreNoLabels() {
        Page page = Page.standard().withoutSplitLabels().headline("Vì sao 40–50% Cổ phiếu / 50–60% Tiền mặt?");

        AllocationReport report = parsed(page.build());

        assertThat(report.stock()).isEqualTo(new Range(40, 50));
        assertThat(report.cash()).isEqualTo(new Range(50, 60));
    }

    @Test
    void rejectsAHeadlineThatDisagreesWithTheLabels() {
        ParseResult result = AllocationReportParser.parse(Page.standard().headline("Vì sao 70–80% Cổ phiếu / 20–30% Tiền mặt?").build());

        assertThat(result).isInstanceOf(Unparsed.class);
    }

    @Test
    void rejectsASplitThatDoesNotAddUpTo100() {
        ParseResult result = AllocationReportParser.parse(Page.standard().cash("40–50%").build());

        assertThat(result).isEqualTo(new Unparsed("the split does not add up to 100%"));
    }

    @Test
    void rejectsAReportWithoutADateOrASplit() {
        assertThat(AllocationReportParser.parse(Page.standard().date(null).build())).isInstanceOf(Unparsed.class);
        assertThat(AllocationReportParser.parse(Page.standard().withoutSplitLabels().build()))
                .isEqualTo(new Unparsed("no cash / stock split found"));
    }

    @Test
    void ignoresOtherDocuments() {
        List<PageText> page = List.of(new PageText("BÁO CÁO NGÀNH NGÂN HÀNG", 40, 200, 40), new PageText("Ngày 10/01/2025", 400, 470, 40),
                new PageText("70–80%", 60, 88, 140));

        assertThat(AllocationReportParser.parse(page)).isInstanceOf(NotAllocation.class);
    }

    @Test
    void leavesTheChartOutWhenALabelHasNoRange() {
        AllocationReport report = parsed(Page.standard().chartRange(1, null).build());

        assertThat(report.stock()).isEqualTo(new Range(40, 50));
        assertThat(report.history()).isEmpty();
    }

    @Test
    void leavesTheChartOutWhenTwoRangesSitOverOneLabel() {
        // Same count as the labels, but the second range moved over the first label.
        AllocationReport report = parsed(Page.standard().chartRangeX(1, 62).build());

        assertThat(report.history()).isEmpty();
    }

    @Test
    void leavesTheChartOutWhenItsLastWeekIsNotTheReportDate() {
        AllocationReport report = parsed(Page.standard().date("Ngày 17/01/2025").build());

        assertThat(report.reportDate()).isEqualTo(LocalDate.of(2025, 1, 17));
        assertThat(report.history()).isEmpty();
    }

    @Test
    void readsVietnameseNumbers() {
        assertThat(AllocationReportParser.number("1.659,55")).isEqualByComparingTo(new BigDecimal("1659.55"));
        assertThat(AllocationReportParser.number("−1,83")).isEqualByComparingTo(new BigDecimal("-1.83"));
        assertThat(AllocationReportParser.number("+0,34")).isEqualByComparingTo(new BigDecimal("0.34"));
    }

    @Test
    void weekLabelsTakeTheReportYearUnlessTheyAreInALaterMonth() {
        LocalDate report = LocalDate.of(2025, 1, 10);
        assertThat(AllocationReportParser.week("03/01", report)).contains(LocalDate.of(2025, 1, 3));
        assertThat(AllocationReportParser.week("27/12", report)).contains(LocalDate.of(2024, 12, 27));
        assertThat(AllocationReportParser.week("31/02", report)).isEmpty();
    }

    @Test
    void labelsThatAgreeWithTheHeadlineAreAcceptedAndAMissingCashLabelFallsBackToTheHeadline() {
        assertThat(parsed(Page.standard().headline("Vì sao 40–50% Cổ phiếu / 50–60% Tiền mặt?").build()).stock()).isEqualTo(new Range(40, 50));

        List<PageText> noCashLabel = without(Page.standard().headline("Vì sao 40–50% Cổ phiếu / 50–60% Tiền mặt?").build(), "TIỀN MẶT");
        assertThat(parsed(noCashLabel).cash()).isEqualTo(new Range(50, 60));

        List<PageText> cashDiffers = Page.standard().headline("Vì sao 40–50% Cổ phiếu / 45–55% Tiền mặt?").build();
        assertThat(AllocationReportParser.parse(cashDiffers)).isEqualTo(new Unparsed("the headline and the labelled split differ"));
    }

    @Test
    void reversedOrOutOfRangeSplitsAreRejectedEvenWhenTheyAddUp() {
        List<PageText> reversed = replace(replace(Page.standard().build(), "40–50%", "50–40%", 140), "50–60%", "60–50%", 140);
        assertThat(AllocationReportParser.parse(reversed)).isEqualTo(new Unparsed("the split does not add up to 100%"));

        List<PageText> tooHigh = replace(replace(Page.standard().build(), "40–50%", "90–110%", 140), "50–60%", "0–10%", 140);
        assertThat(AllocationReportParser.parse(tooHigh)).isInstanceOf(Unparsed.class);
    }

    @Test
    void anImpossibleReportDateIsUnparsed() {
        assertThat(AllocationReportParser.parse(Page.standard().date("Ngày 31/02/2025").build())).isEqualTo(new Unparsed("no report date"));
    }

    @Test
    void optionalPartsMayBeMissing() {
        List<PageText> page = without(without(without(Page.standard().build(), "1.250,40 (-1,25% tuần) · RSI(14) 38,5"),
                "Thị trường biến động mạnh,"), "ưu tiên giữ tiền mặt.");

        AllocationReport report = parsed(page);

        assertThat(report.vnindexClose()).isNull();
        assertThat(report.rsi14()).isNull();
        assertThat(report.summary()).isNull();
        assertThat(report.stance()).isEqualTo("GIẢM TỶ TRỌNG CỔ PHIẾU");
    }

    @Test
    void shortOrSymbolOnlyLinesAreNotTheStanceAndLongSummariesAreCapped() {
        List<PageText> page = without(Page.standard().build(), "GIẢM TỶ TRỌNG CỔ PHIẾU");
        page.add(new PageText("ABC", 40, 60, 85));
        page.add(new PageText("— 123 —", 40, 80, 88));
        page.add(new PageText("x".repeat(2100), 40, 130, 120));

        AllocationReport report = parsed(page);

        assertThat(report.stance()).isNull();
        assertThat(report.summary()).isNull();

        List<PageText> longSummary = Page.standard().build();
        longSummary.add(new PageText("y".repeat(2100), 40, 130, 125));
        assertThat(parsed(longSummary).summary()).hasSize(2000);
    }

    @Test
    void aRangeBelowItsLabelIsNotTheSplit() {
        List<PageText> below = replace(Page.standard().build(), "40–50%", "40–50%", 160);

        assertThat(AllocationReportParser.parse(below)).isEqualTo(new Unparsed("no cash / stock split found"));
    }

    @Test
    void chartsWithoutLabelsWithInvalidValuesOrOutOfOrderWeeksAreLeftOut() {
        List<PageText> noLabels = Page.standard().build().stream().filter(s -> !s.text().matches("\\d{2}/\\d{2}")).toList();
        assertThat(parsed(noLabels).history()).isEmpty();

        assertThat(parsed(Page.standard().chartRange(2, "70–60%").build()).history()).as("invalid range").isEmpty();

        List<PageText> badDate = replace(Page.standard().build(), "27/12", "32/12", 300);
        assertThat(parsed(badDate).history()).as("impossible week").isEmpty();

        List<PageText> outOfOrder = replace(Page.standard().build(), "27/12", "05/01", 300);
        assertThat(parsed(outOfOrder).history()).as("weeks must increase").isEmpty();

        List<PageText> noHeading = without(Page.standard().build(), "LỊCH SỬ KHUYẾN NGHỊ 4 TUẦN");
        assertThat(parsed(noHeading).history()).isEmpty();
    }

    @Test
    void aSecondRowOfDatesDoesNotChangeTheLabelRow() {
        List<PageText> page = Page.standard().build();
        page.add(new PageText("01/01", 40, 62, 315));

        assertThat(parsed(page).history()).hasSize(4);
    }

    private static List<PageText> without(List<PageText> page, String text) {
        List<PageText> result = new ArrayList<>(page);
        assertThat(result.removeIf(s -> s.text().equals(text))).as(text).isTrue();
        return result;
    }

    /** Replaces the first segment with this text (the split ranges come before the chart's) and moves it to {@code y}. */
    private static List<PageText> replace(List<PageText> page, String text, String replacement, double y) {
        List<PageText> result = new ArrayList<>();
        boolean found = false;
        for (PageText s : page) {
            if (!found && s.text().equals(text)) {
                result.add(new PageText(replacement, s.x0(), s.x1(), y));
                found = true;
            } else {
                result.add(s);
            }
        }
        assertThat(found).as(text).isTrue();
        return result;
    }

    private static AllocationReport parsed(List<PageText> page) {
        ParseResult result = AllocationReportParser.parse(page);
        assertThat(result).isInstanceOf(Parsed.class);
        return ((Parsed) result).report();
    }

    /** A page-1 layout: text, x0, x1, y (top-down), as {@link AllocationPageReader} produces. */
    static final class Page {

        private String date = "Ngày 10/01/2025";
        private String cash = "50–60%";
        private boolean labels = true;
        private String headline;
        private final String[] chart = {"60–70%", "50–60%", "50–60%", "40–50%"};
        private final double[] chartX = {60, 124, 188, 252};

        static Page standard() {
            return new Page();
        }

        Page date(String value) {
            date = value;
            return this;
        }

        Page cash(String value) {
            cash = value;
            return this;
        }

        Page withoutSplitLabels() {
            labels = false;
            return this;
        }

        Page headline(String value) {
            headline = value;
            return this;
        }

        Page chartRange(int index, String value) {
            chart[index] = value;
            return this;
        }

        Page chartRangeX(int index, double x) {
            chartX[index] = x;
            return this;
        }

        List<PageText> build() {
            List<PageText> page = new ArrayList<>();
            page.add(new PageText("BÁO CÁO KHUYẾN NGHỊ PHÂN BỔ TIỀN MẶT — CỔ PHIẾU", 40, 260, 40));
            if (date != null) {
                page.add(new PageText(date, 400, 470, 40));
            }
            page.add(new PageText("KHUYẾN NGHỊ TỶ TRỌNG", 40, 140, 70));
            page.add(new PageText("GIẢM TỶ TRỌNG CỔ PHIẾU", 40, 150, 90));
            page.add(new PageText("Thị trường biến động mạnh,", 40, 160, 105));
            page.add(new PageText("ưu tiên giữ tiền mặt.", 40, 130, 115));
            if (headline != null) {
                page.add(new PageText(headline, 250, 450, 90));
            }
            if (labels) {
                page.add(new PageText("40–50%", 60, 88, 140));
                page.add(new PageText("CỔ PHIẾU", 58, 98, 150));
                page.add(new PageText(cash, 160, 188, 140));
                page.add(new PageText("TIỀN MẶT", 158, 198, 150));
            }
            page.add(new PageText("VN-Index", 40, 80, 170));
            page.add(new PageText("1.250,40 (-1,25% tuần) · RSI(14) 38,5", 100, 260, 170));
            page.add(new PageText("LỊCH SỬ KHUYẾN NGHỊ 4 TUẦN", 40, 170, 200));
            String[] weeks = {"20/12", "27/12", "03/01", "10/01"};
            for (int i = 0; i < weeks.length; i++) {
                if (chart[i] != null) {
                    page.add(new PageText(chart[i], chartX[i], chartX[i] + 28, 260));
                }
                page.add(new PageText(weeks[i], 60 + 64 * i + 3, 60 + 64 * i + 25, 300));
            }
            page.add(new PageText("YẾU TỐ ỦNG HỘ", 40, 110, 330));
            return page;
        }
    }
}
