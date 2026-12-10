package com.investary.vault.application;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.investary.common.web.PageResponse;
import com.investary.vault.application.VaultExceptions.VaultNoteNotFoundException;
import com.investary.vault.application.VaultViews.NoteDetail;
import com.investary.vault.application.VaultViews.NoteSummary;
import com.investary.vault.application.VaultViews.SectionView;
import com.investary.vault.application.VaultViews.VaultOverview;
import com.investary.vault.domain.VaultNoteKind;
import com.investary.vault.parsing.MarkdownNoteParser;
import com.investary.vault.parsing.ParsedNote;
import com.investary.vault.persistence.VaultNoteStore;
import com.investary.vault.persistence.VaultNoteStore.NoteRow;
import com.investary.vault.storage.VaultFiles;

/**
 * Read side of personal notes, for the API and for the knowledge index. Notes are parsed from their stored markdown
 * each time, so the sections always match the stored content.
 */
@Service
@Transactional(readOnly = true)
public class VaultQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final VaultNoteStore store;
    private final VaultFiles files;

    public VaultQueryService(VaultNoteStore store, VaultFiles files) {
        this.store = store;
        this.files = files;
    }

    public PageResponse<NoteSummary> list(VaultNoteKind kind, String ticker, String query, int page, int size) {
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int pageNumber = Math.max(0, page);
        String tickerValue = blankToNull(ticker) == null ? null : ticker.strip().toUpperCase(Locale.ROOT);
        String queryValue = blankToNull(query);
        long total = store.count(kind, tickerValue, queryValue);
        List<NoteSummary> content = store.list(kind, tickerValue, queryValue, pageSize, (long) pageNumber * pageSize).stream()
                .map(VaultQueryService::summary).toList();
        return new PageResponse<>(content, pageNumber, pageSize, total, (int) ((total + pageSize - 1) / pageSize));
    }

    public NoteDetail get(UUID id) {
        NoteRow row = store.find(id).orElseThrow(() -> new VaultNoteNotFoundException(id));
        List<SectionView> sections = parse(row).sections().stream()
                .map(section -> new SectionView(section.label(), section.date(), section.text())).toList();
        return new NoteDetail(row.id(), row.kind(), row.title(), row.ticker(), row.noteDate(), row.entryCount(), row.importedAt(),
                row.updatedAt(), sections);
    }

    /** The parsed note, for indexing; empty when it no longer exists. */
    public Optional<NoteText> text(UUID id) {
        return store.find(id).map(row -> new NoteText(row.id(), row.title(), row.ticker(), parse(row)));
    }

    /** @throws VaultNoteNotFoundException for an unknown note */
    public NoteSummary require(UUID id) {
        return store.find(id).map(VaultQueryService::summary).orElseThrow(() -> new VaultNoteNotFoundException(id));
    }

    public List<NoteSummary> findAll(Collection<UUID> ids) {
        return store.findAll(ids).stream().map(VaultQueryService::summary).toList();
    }

    public VaultOverview overview() {
        Map<VaultNoteKind, Long> byKind = new EnumMap<>(VaultNoteKind.class);
        for (VaultNoteKind kind : VaultNoteKind.values()) {
            byKind.put(kind, 0L);
        }
        byKind.putAll(store.countsByKind());
        long total = byKind.values().stream().mapToLong(Long::longValue).sum();
        return new VaultOverview(files.rootExists(), total, byKind);
    }

    private static ParsedNote parse(NoteRow row) {
        return MarkdownNoteParser.parse(row.kind().folder() + "/" + fileName(row), row.content());
    }

    /** A path that parses to the stored kind and ticker; the real path is not needed to parse the content. */
    private static String fileName(NoteRow row) {
        return switch (row.kind()) {
            case TICKER -> row.ticker() + ".md";
            case DAILY -> (row.noteDate() == null ? "note" : row.noteDate().toString()) + ".md";
            case THEME -> "note.md";
        };
    }

    private static NoteSummary summary(NoteRow row) {
        return new NoteSummary(row.id(), row.kind(), row.title(), row.ticker(), row.noteDate(), row.entryCount(), row.importedAt(),
                row.updatedAt());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** A note ready for indexing: stored title and ticker plus its parsed sections. */
    public record NoteText(UUID id, String title, String ticker, ParsedNote note) {
    }
}
