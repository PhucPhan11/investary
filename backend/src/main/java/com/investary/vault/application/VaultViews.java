package com.investary.vault.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.investary.vault.domain.VaultNoteKind;

/**
 * Read models of personal notes. None of them carries a file path.
 */
public final class VaultViews {

    private VaultViews() {
    }

    public record NoteSummary(UUID id, VaultNoteKind kind, String title, String ticker, LocalDate noteDate, int entryCount,
                              Instant importedAt, Instant updatedAt) {
    }

    /**
     * @param sections the note as plain-text sections, newest entry last (file order)
     */
    public record NoteDetail(UUID id, VaultNoteKind kind, String title, String ticker, LocalDate noteDate, int entryCount,
                             Instant importedAt, Instant updatedAt, List<SectionView> sections) {
    }

    public record SectionView(String label, LocalDate date, String text) {
    }

    /**
     * @param rootFound whether the notes folder exists
     */
    public record VaultOverview(boolean rootFound, long total, Map<VaultNoteKind, Long> byKind) {
    }

    /**
     * Counts of one sync. Nothing is removed when the notes folder is missing ({@code rootFound} false).
     *
     * @param skipped files over the size or count limit
     * @param invalid files that are not valid UTF-8 or not a note (e.g. a ticker file whose name is not a ticker)
     */
    public record SyncResult(boolean rootFound, int scanned, int added, int updated, int unchanged, int removed, int skipped,
                             int invalid) {
    }
}
