package com.investary.knowledge.search;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.investary.knowledge.KnowledgeSourceType;

/**
 * Optional retrieval filters. {@code from}/{@code to} apply to the source date (publication date, or
 * the email sent date when no publication date is known).
 *
 * @param ticker      matches chunks that name the ticker, or documents whose metadata ticker it is
 * @param documentIds with {@code messageIds} and {@code noteIds}, restricts retrieval to these library documents, emails
 *                    and personal notes (a notebook's sources). All {@code null} means no restriction; empty sets mean
 *                    "no sources", so nothing matches.
 * @param excludeNotes leaves out the user's personal notes: for portfolio intelligence, which works from research only
 */
public record SearchFilters(String ticker, String brokerage, KnowledgeSourceType sourceType, LocalDate from, LocalDate to,
                            Set<UUID> documentIds, Set<UUID> messageIds, Set<UUID> noteIds, boolean excludeNotes) {

    public static final SearchFilters NONE = new SearchFilters(null, null, null, null, null);

    /** No restriction except that personal notes are left out. */
    public static final SearchFilters RESEARCH_ONLY = NONE.withoutNotes();

    public SearchFilters {
        ticker = blankToNull(ticker) == null ? null : ticker.strip().toUpperCase(Locale.ROOT);
        brokerage = blankToNull(brokerage);
        if (documentIds != null || messageIds != null || noteIds != null) {
            documentIds = documentIds == null ? Set.of() : Set.copyOf(documentIds);
            messageIds = messageIds == null ? Set.of() : Set.copyOf(messageIds);
            noteIds = noteIds == null ? Set.of() : Set.copyOf(noteIds);
        }
    }

    public SearchFilters(String ticker, String brokerage, KnowledgeSourceType sourceType, LocalDate from, LocalDate to) {
        this(ticker, brokerage, sourceType, from, to, null, null, null, false);
    }

    /** Restricts these filters to the given documents and emails. */
    public SearchFilters scopedTo(Set<UUID> documents, Set<UUID> messages) {
        return scopedTo(documents, messages, Set.of());
    }

    /** Restricts these filters to the given documents, emails and personal notes. */
    public SearchFilters scopedTo(Set<UUID> documents, Set<UUID> messages, Set<UUID> notes) {
        return new SearchFilters(ticker, brokerage, sourceType, from, to,
                documents == null ? Set.of() : documents, messages == null ? Set.of() : messages, notes == null ? Set.of() : notes,
                excludeNotes);
    }

    public boolean scoped() {
        return documentIds != null;
    }

    /** True when the filters are scoped to an empty set of sources, so no chunk can match. */
    public boolean emptyScope() {
        return scoped() && documentIds.isEmpty() && messageIds.isEmpty() && noteIds.isEmpty();
    }

    public SearchFilters withBrokerage(String value) {
        return new SearchFilters(ticker, value, sourceType, from, to, documentIds, messageIds, noteIds, excludeNotes);
    }

    /** These filters without personal notes. */
    public SearchFilters withoutNotes() {
        return new SearchFilters(ticker, brokerage, sourceType, from, to, documentIds, messageIds, noteIds, true);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
