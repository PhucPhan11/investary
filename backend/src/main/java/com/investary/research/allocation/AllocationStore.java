package com.investary.research.allocation;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.investary.research.allocation.AllocationReportParser.AllocationReport;
import com.investary.research.allocation.AllocationReportParser.HistoryPoint;

/**
 * JDBC state of extracted allocation recommendations ({@code allocation_recommendations}, {@code allocation_history_points}).
 * One row per document; a new extraction replaces it.
 */
@Repository
public class AllocationStore {

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public AllocationStore(NamedParameterJdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /** Replaces the recommendation extracted from {@code documentId}. */
    public void replace(UUID documentId, String brokerage, AllocationReport report) {
        transactions.executeWithoutResult(status -> {
            delete(documentId);
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    insert into allocation_recommendations (id, document_id, brokerage, report_date, stance, summary, stock_min,
                        stock_max, cash_min, cash_max, vnindex_close, vnindex_week_pct, rsi14, extraction_method)
                    values (:id, :document, :brokerage, :date, :stance, :summary, :stockMin, :stockMax, :cashMin, :cashMax,
                        :close, :weekPct, :rsi, :method)""",
                    new MapSqlParameterSource("id", id).addValue("document", documentId)
                            .addValue("brokerage", truncate(brokerage, 200)).addValue("date", Date.valueOf(report.reportDate()))
                            .addValue("stance", truncate(report.stance(), 200)).addValue("summary", truncate(report.summary(), 2000))
                            .addValue("stockMin", report.stock().min()).addValue("stockMax", report.stock().max())
                            .addValue("cashMin", report.cash().min()).addValue("cashMax", report.cash().max())
                            .addValue("close", report.vnindexClose()).addValue("weekPct", report.vnindexWeekPct())
                            .addValue("rsi", report.rsi14()).addValue("method", AllocationReportParser.METHOD));
            for (HistoryPoint point : report.history()) {
                jdbc.update("""
                        insert into allocation_history_points (recommendation_id, week_date, stock_min, stock_max)
                        values (:id, :week, :min, :max)""",
                        new MapSqlParameterSource("id", id).addValue("week", Date.valueOf(point.week()))
                                .addValue("min", point.stock().min()).addValue("max", point.stock().max()));
            }
        });
    }

    /** @return whether a recommendation was removed */
    public boolean delete(UUID documentId) {
        return jdbc.update("delete from allocation_recommendations where document_id = :document",
                new MapSqlParameterSource("document", documentId)) > 0;
    }

    /**
     * Stored recommendations with their history, newest report first. {@code brokerage} null means all.
     */
    public List<StoredRecommendation> list(String brokerage) {
        MapSqlParameterSource params = new MapSqlParameterSource("brokerage", brokerage);
        Map<UUID, StoredRecommendation> rows = new LinkedHashMap<>();
        jdbc.query("""
                select id, document_id, brokerage, report_date, stance, summary, stock_min, stock_max, cash_min, cash_max,
                       vnindex_close, vnindex_week_pct, rsi14, extracted_at
                from allocation_recommendations
                where cast(:brokerage as varchar) is null or lower(brokerage) = lower(cast(:brokerage as varchar))
                order by report_date desc, extracted_at desc, id""", params,
                rs -> {
                    StoredRecommendation row = row(rs);
                    rows.put(row.id(), row);
                });
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<HistoryPoint>> history = history(rows.keySet());
        List<StoredRecommendation> result = new ArrayList<>(rows.size());
        rows.values().forEach(row -> result.add(row.withHistory(history.getOrDefault(row.id(), List.of()))));
        return result;
    }

    private Map<UUID, List<HistoryPoint>> history(Collection<UUID> ids) {
        Map<UUID, List<HistoryPoint>> result = new LinkedHashMap<>();
        jdbc.query("""
                select recommendation_id, week_date, stock_min, stock_max from allocation_history_points
                where recommendation_id in (:ids) order by recommendation_id, week_date""",
                new MapSqlParameterSource("ids", ids),
                rs -> {
                    result.computeIfAbsent(rs.getObject("recommendation_id", UUID.class), k -> new ArrayList<>())
                            .add(new HistoryPoint(rs.getDate("week_date").toLocalDate(),
                                    new AllocationReportParser.Range(rs.getInt("stock_min"), rs.getInt("stock_max"))));
                });
        return result;
    }

    private static StoredRecommendation row(ResultSet rs) throws SQLException {
        Timestamp extracted = rs.getTimestamp("extracted_at");
        return new StoredRecommendation(rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class), rs.getString("brokerage"),
                rs.getDate("report_date").toLocalDate(), rs.getString("stance"), rs.getString("summary"), rs.getInt("stock_min"),
                rs.getInt("stock_max"), rs.getInt("cash_min"), rs.getInt("cash_max"), rs.getBigDecimal("vnindex_close"),
                rs.getBigDecimal("vnindex_week_pct"), rs.getBigDecimal("rsi14"), extracted == null ? null : extracted.toInstant(), List.of());
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    /** A stored recommendation; {@code history} is the brokerage's chart printed in the same report, oldest first. */
    public record StoredRecommendation(UUID id, UUID documentId, String brokerage, LocalDate reportDate, String stance, String summary,
                                       int stockMin, int stockMax, int cashMin, int cashMax, BigDecimal vnindexClose,
                                       BigDecimal vnindexWeekPct, BigDecimal rsi14, Instant extractedAt, List<HistoryPoint> history) {

        StoredRecommendation withHistory(List<HistoryPoint> points) {
            return new StoredRecommendation(id, documentId, brokerage, reportDate, stance, summary, stockMin, stockMax, cashMin, cashMax,
                    vnindexClose, vnindexWeekPct, rsi14, extractedAt, List.copyOf(points));
        }
    }
}
