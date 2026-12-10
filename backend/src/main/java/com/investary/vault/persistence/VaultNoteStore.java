package com.investary.vault.persistence;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.investary.vault.domain.VaultNoteKind;

/**
 * JDBC state of personal notes in {@code vault_notes}. The relative path is the sync key; it stays in this module.
 */
@Repository
public class VaultNoteStore {

    private final NamedParameterJdbcTemplate jdbc;

    public VaultNoteStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return relative path → id and content hash of every stored note */
    public Map<String, Stored> stored() {
        Map<String, Stored> result = new HashMap<>();
        jdbc.query("select id, relative_path, content_sha256 from vault_notes", rs -> {
            result.put(rs.getString("relative_path"), new Stored(rs.getObject("id", UUID.class), rs.getString("content_sha256")));
        });
        return result;
    }

    public void insert(UUID id, String relativePath, Values values) {
        jdbc.update("""
                insert into vault_notes (id, relative_path, kind, title, ticker, note_date, content, content_sha256, entry_count)
                values (:id, :path, :kind, :title, :ticker, :date, :content, :sha, :entries)""",
                values.params().addValue("id", id).addValue("path", relativePath));
    }

    public void update(UUID id, Values values) {
        jdbc.update("""
                update vault_notes
                set kind = :kind, title = :title, ticker = :ticker, note_date = :date, content = :content, content_sha256 = :sha,
                    entry_count = :entries, updated_at = now()
                where id = :id""",
                values.params().addValue("id", id));
    }

    public int delete(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.update("delete from vault_notes where id in (:ids)", new MapSqlParameterSource("ids", ids));
    }

    public Optional<NoteRow> find(UUID id) {
        return jdbc.query(SELECT + " where id = :id", new MapSqlParameterSource("id", id), VaultNoteStore::row).stream().findFirst();
    }

    public List<NoteRow> findAll(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(SELECT + " where id in (:ids) order by note_date desc nulls last, title",
                new MapSqlParameterSource("ids", ids), VaultNoteStore::row);
    }

    /**
     * Notes matching the optional kind, ticker and text query (title or content, case-insensitive), newest first.
     */
    public List<NoteRow> list(VaultNoteKind kind, String ticker, String query, int limit, long offset) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("limit", limit).addValue("offset", offset);
        return jdbc.query(SELECT + where(kind, ticker, query, params)
                + " order by note_date desc nulls last, title, id limit :limit offset :offset", params, VaultNoteStore::row);
    }

    public long count(VaultNoteKind kind, String ticker, String query) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        Long value = jdbc.queryForObject("select count(*) from vault_notes" + where(kind, ticker, query, params), params, Long.class);
        return value == null ? 0 : value;
    }

    /** @return kind → number of notes */
    public Map<VaultNoteKind, Long> countsByKind() {
        Map<VaultNoteKind, Long> result = new HashMap<>();
        jdbc.query("select kind, count(*) as n from vault_notes group by kind",
                rs -> {
                    result.put(VaultNoteKind.valueOf(rs.getString("kind")), rs.getLong("n"));
                });
        return result;
    }

    private static String where(VaultNoteKind kind, String ticker, String query, MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder(" where true");
        if (kind != null) {
            where.append(" and kind = :kind");
            params.addValue("kind", kind.name());
        }
        if (ticker != null) {
            where.append(" and (ticker = :ticker or content like :tickerWord)");
            params.addValue("ticker", ticker).addValue("tickerWord", "%" + ticker + "%");
        }
        if (query != null) {
            where.append(" and (title ilike :query or content ilike :query)");
            params.addValue("query", "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return where.toString();
    }

    private static final String SELECT = """
            select id, kind, title, ticker, note_date, content, content_sha256, entry_count, imported_at, updated_at
            from vault_notes""";

    private static NoteRow row(ResultSet rs, int row) throws SQLException {
        Date date = rs.getDate("note_date");
        return new NoteRow(rs.getObject("id", UUID.class), VaultNoteKind.valueOf(rs.getString("kind")), rs.getString("title"),
                rs.getString("ticker"), date == null ? null : date.toLocalDate(), rs.getString("content"),
                rs.getString("content_sha256"), rs.getInt("entry_count"), instant(rs, "imported_at"), instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    public record Stored(UUID id, String contentSha256) {
    }

    /** Values written for one note. */
    public record Values(VaultNoteKind kind, String title, String ticker, LocalDate noteDate, String content, String contentSha256,
                         int entryCount) {

        MapSqlParameterSource params() {
            return new MapSqlParameterSource().addValue("kind", kind.name()).addValue("title", truncate(title, 500))
                    .addValue("ticker", ticker).addValue("date", noteDate == null ? null : Date.valueOf(noteDate))
                    .addValue("content", content).addValue("sha", contentSha256).addValue("entries", entryCount);
        }

        private static String truncate(String value, int max) {
            return value.length() <= max ? value : value.substring(0, max);
        }
    }

    /** A stored note without its path. {@code content} is the original markdown. */
    public record NoteRow(UUID id, VaultNoteKind kind, String title, String ticker, LocalDate noteDate, String content,
                          String contentSha256, int entryCount, Instant importedAt, Instant updatedAt) {
    }
}
