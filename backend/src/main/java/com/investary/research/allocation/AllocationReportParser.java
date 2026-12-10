package com.investary.research.allocation;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.investary.research.link.Keywords;

/**
 * Reads a brokerage "cash / stock allocation" report (TCBS: "Báo cáo khuyến nghị phân bổ Tiền mặt — Cổ phiếu") from the
 * positioned text of its first page. Pure and deterministic: values are copied from the page, never inferred.
 * <ul>
 *   <li>Detection by the page title, not the file name.</li>
 *   <li>The split comes from the ranges printed above the "CỔ PHIẾU" / "TIỀN MẶT" labels and/or the headline
 *       "70–80% Cổ phiếu / 20–30% Tiền mặt". When both are present they must agree, and the two ranges must add up to
 *       100% at both ends; otherwise the report is {@link Unparsed}.</li>
 *   <li>The 8-week history chart is matched by position (each range above its week label). It is used only when every
 *       label has exactly one range and the last label is the report's own date; otherwise it is left out.</li>
 * </ul>
 */
public final class AllocationReportParser {

    public static final String METHOD = "ALLOCATION_RULES_V1";

    private static final Pattern RANGE = Pattern.compile("^(\\d{1,3})\\s*[–—-]\\s*(\\d{1,3})\\s*%$");
    private static final Pattern HEADLINE = Pattern.compile(
            "(\\d{1,3})\\s*[–—-]\\s*(\\d{1,3})\\s*%\\s*cổ\\s*phiếu\\s*/\\s*(\\d{1,3})\\s*[–—-]\\s*(\\d{1,3})\\s*%\\s*tiền\\s*mặt",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern DATE = Pattern.compile("Ngày\\s+(\\d{1,2})/(\\d{1,2})/(\\d{4})");
    private static final Pattern WEEK = Pattern.compile("^(\\d{1,2})/(\\d{1,2})$");
    private static final Pattern VNINDEX = Pattern.compile(
            "^(\\d{1,3}(?:\\.\\d{3})*,\\d+)\\s*\\(([+\\-−–]?\\s*\\d+(?:,\\d+)?)%\\s*tuần\\)\\s*·\\s*RSI\\s*\\(14\\)\\s*(\\d+(?:,\\d+)?)$");
    private static final Locale VI = Locale.forLanguageTag("vi");

    /** Range above its label: at most this far above (points) and this far off-centre. */
    private static final double LABEL_RISE = 30;
    private static final double LABEL_OFFSET = 30;
    /** Chart range to week label: at most this far off-centre. */
    private static final double CHART_OFFSET = 16;

    private AllocationReportParser() {
    }

    public static ParseResult parse(List<PageText> page) {
        if (page.stream().noneMatch(s -> key(s.text()).contains("khuyennghiphanbotienmat"))) {
            return new NotAllocation();
        }
        LocalDate reportDate = reportDate(page).orElse(null);
        if (reportDate == null) {
            return new Unparsed("no report date");
        }

        Optional<Range[]> headline = headline(page);
        Optional<PageText> anchor = first(page, s -> key(s.text()).equals("khuyennghitytrong"));
        Optional<PageText> stockLabel = label(page, anchor, "cophieu");
        Optional<PageText> cashLabel = label(page, anchor, "tienmat");
        Optional<PageText> stockText = stockLabel.flatMap(l -> rangeAbove(page, l));
        Optional<PageText> cashText = cashLabel.flatMap(l -> rangeAbove(page, l));

        Range stock;
        Range cash;
        if (stockText.isPresent() && cashText.isPresent()) {
            stock = range(stockText.get().text()).orElse(null);
            cash = range(cashText.get().text()).orElse(null);
            if (headline.isPresent() && (!headline.get()[0].equals(stock) || !headline.get()[1].equals(cash))) {
                return new Unparsed("the headline and the labelled split differ");
            }
        } else if (headline.isPresent()) {
            stock = headline.get()[0];
            cash = headline.get()[1];
        } else {
            return new Unparsed("no cash / stock split found");
        }
        if (stock == null || cash == null || !stock.valid() || !cash.valid()
                || stock.min() + cash.max() != 100 || stock.max() + cash.min() != 100) {
            return new Unparsed("the split does not add up to 100%");
        }

        double splitY = stockText.map(PageText::y).orElse(anchor.map(a -> a.y() + 80).orElse(Double.MAX_VALUE));
        Optional<PageText> stance = anchor.flatMap(a -> first(page,
                s -> s.y() > a.y() && s.y() < splitY && s.x0() < a.x1() && isHeading(s.text())));
        String summary = stance.map(st -> summary(page, anchor.get(), st, splitY)).orElse(null);

        BigDecimal close = null;
        BigDecimal weekPct = null;
        BigDecimal rsi = null;
        for (PageText segment : page) {
            Matcher m = VNINDEX.matcher(segment.text());
            if (m.matches()) {
                close = number(m.group(1));
                weekPct = number(m.group(2));
                rsi = number(m.group(3));
                break;
            }
        }

        return new Parsed(new AllocationReport(reportDate, stance.map(PageText::text).orElse(null), summary, stock, cash, close, weekPct,
                rsi, history(page, reportDate)));
    }

    // ---- split ----

    private static Optional<Range[]> headline(List<PageText> page) {
        for (PageText segment : page) {
            Matcher m = HEADLINE.matcher(segment.text());
            if (m.find()) {
                return Optional.of(new Range[] {
                        new Range(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))),
                        new Range(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)))});
            }
        }
        return Optional.empty();
    }

    /** The first label with this key below the anchor (or anywhere when there is no anchor). */
    private static Optional<PageText> label(List<PageText> page, Optional<PageText> anchor, String labelKey) {
        double from = anchor.map(PageText::y).orElse(-1.0);
        return first(page, s -> s.y() > from && key(s.text()).equals(labelKey));
    }

    private static Optional<PageText> rangeAbove(List<PageText> page, PageText label) {
        return page.stream()
                .filter(s -> RANGE.matcher(s.text()).matches())
                .filter(s -> label.y() - s.y() > 0 && label.y() - s.y() <= LABEL_RISE)
                .filter(s -> Math.abs(s.centre() - label.centre()) <= LABEL_OFFSET)
                .min(Comparator.comparingDouble(s -> Math.abs(s.centre() - label.centre())));
    }

    private static String summary(List<PageText> page, PageText anchor, PageText stance, double splitY) {
        List<String> lines = page.stream()
                .filter(s -> s.y() > stance.y() && s.y() < splitY && s.x0() < anchor.x1() && s != stance)
                .sorted(Comparator.comparingDouble(PageText::y).thenComparingDouble(PageText::x0))
                .map(PageText::text)
                .toList();
        if (lines.isEmpty()) {
            return null;
        }
        String text = String.join(" ", lines).replaceAll("\\s+", " ").strip();
        return text.length() <= 2000 ? text : text.substring(0, 2000);
    }

    // ---- history chart ----

    /** TCBS's own history chart, or an empty list when it cannot be read without guessing. */
    static List<HistoryPoint> history(List<PageText> page, LocalDate reportDate) {
        Optional<PageText> heading = first(page, s -> key(s.text()).startsWith("lichsukhuyennghi"));
        if (heading.isEmpty()) {
            return List.of();
        }
        double top = heading.get().y();
        double bottom = page.stream().filter(s -> s.y() > top && key(s.text()).contains("yeuto"))
                .mapToDouble(PageText::y).min().orElse(Double.MAX_VALUE);

        List<PageText> weeks = page.stream().filter(s -> s.y() > top && s.y() < bottom && WEEK.matcher(s.text()).matches()).toList();
        if (weeks.isEmpty()) {
            return List.of();
        }
        // The label row is the line holding most week labels.
        double rowY = weeks.stream().map(PageText::y)
                .max(Comparator.comparingLong(y -> weeks.stream().filter(w -> Math.abs(w.y() - y) <= AllocationPageReader.SAME_LINE).count()))
                .orElseThrow();
        List<PageText> labels = weeks.stream().filter(w -> Math.abs(w.y() - rowY) <= AllocationPageReader.SAME_LINE)
                .sorted(Comparator.comparingDouble(PageText::x0)).toList();
        List<PageText> ranges = page.stream().filter(s -> s.y() > top && s.y() < rowY && RANGE.matcher(s.text()).matches()).toList();
        if (ranges.size() != labels.size()) {
            return List.of();
        }

        List<HistoryPoint> points = new ArrayList<>();
        Set<PageText> used = new HashSet<>();
        for (PageText label : labels) {
            List<PageText> near = ranges.stream().filter(r -> Math.abs(r.centre() - label.centre()) <= CHART_OFFSET).toList();
            if (near.size() != 1 || !used.add(near.getFirst())) {
                return List.of();
            }
            Optional<Range> value = range(near.getFirst().text());
            Optional<LocalDate> week = week(label.text(), reportDate);
            if (value.isEmpty() || !value.get().valid() || week.isEmpty()) {
                return List.of();
            }
            points.add(new HistoryPoint(week.get(), value.get()));
        }
        if (!points.getLast().week().equals(reportDate)) {
            return List.of();
        }
        for (int i = 1; i < points.size(); i++) {
            if (!points.get(i).week().isAfter(points.get(i - 1).week())) {
                return List.of();
            }
        }
        return List.copyOf(points);
    }

    /** A "dd/MM" chart label in the year of the report, or the year before when the month is later than the report's. */
    static Optional<LocalDate> week(String label, LocalDate reportDate) {
        Matcher m = WEEK.matcher(label);
        if (!m.matches()) {
            return Optional.empty();
        }
        int day = Integer.parseInt(m.group(1));
        int month = Integer.parseInt(m.group(2));
        int year = month > reportDate.getMonthValue() ? reportDate.getYear() - 1 : reportDate.getYear();
        try {
            return Optional.of(LocalDate.of(year, month, day));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    // ---- helpers ----

    private static Optional<LocalDate> reportDate(List<PageText> page) {
        for (PageText segment : page) {
            Matcher m = DATE.matcher(segment.text());
            if (m.find()) {
                try {
                    return Optional.of(LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)),
                            Integer.parseInt(m.group(1))));
                } catch (DateTimeException e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    static Optional<Range> range(String text) {
        Matcher m = RANGE.matcher(text.strip());
        return m.matches() ? Optional.of(new Range(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)))) : Optional.empty();
    }

    /** Vietnamese number format: "1.659,55" → 1659.55, "−1,83" → -1.83. */
    static BigDecimal number(String value) {
        String plain = value.replace(" ", "").replace('−', '-').replace('–', '-').replace(".", "").replace(',', '.');
        return new BigDecimal(plain.startsWith("+") ? plain.substring(1) : plain);
    }

    private static boolean isHeading(String text) {
        return text.length() >= 6 && text.chars().anyMatch(Character::isLetter) && text.equals(text.toUpperCase(VI));
    }

    private static Optional<PageText> first(List<PageText> page, java.util.function.Predicate<PageText> test) {
        return page.stream().filter(test).min(Comparator.comparingDouble(PageText::y).thenComparingDouble(PageText::x0));
    }

    static String key(String text) {
        return Keywords.normalize(text).replace(" ", "");
    }

    // ---- results ----

    /** A percentage range such as 70–80%. */
    public record Range(int min, int max) {

        boolean valid() {
            return min >= 0 && max <= 100 && min <= max;
        }
    }

    /** One week of the brokerage's history chart. */
    public record HistoryPoint(LocalDate week, Range stock) {
    }

    /**
     * @param stance  the stance heading as printed, e.g. "DUY TRÌ VỊ THẾ CỔ PHIẾU"
     * @param summary the sentence under the stance, verbatim
     * @param history the report's own history chart, oldest first; empty when it could not be read reliably
     */
    public record AllocationReport(LocalDate reportDate, String stance, String summary, Range stock, Range cash, BigDecimal vnindexClose,
                                   BigDecimal vnindexWeekPct, BigDecimal rsi14, List<HistoryPoint> history) {
    }

    public sealed interface ParseResult permits NotAllocation, Unparsed, Parsed {
    }

    /** Not an allocation report. */
    public record NotAllocation() implements ParseResult {
    }

    /** An allocation report whose figures could not be read safely; nothing is stored. */
    public record Unparsed(String reason) implements ParseResult {
    }

    public record Parsed(AllocationReport report) implements ParseResult {
    }
}
