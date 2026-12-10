package com.investary.vault.api;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.investary.common.web.PageResponse;
import com.investary.vault.application.VaultQueryService;
import com.investary.vault.application.VaultSyncService;
import com.investary.vault.application.VaultViews.NoteDetail;
import com.investary.vault.application.VaultViews.NoteSummary;
import com.investary.vault.application.VaultViews.SyncResult;
import com.investary.vault.application.VaultViews.VaultOverview;
import com.investary.vault.domain.VaultNoteKind;

/**
 * Personal notes. Local-only (see {@code LocalOnlyRequestFilter}): notes can hold the user's own decisions. Responses
 * never contain the notes folder or file paths.
 */
@RestController
@RequestMapping("/api/v1/notes")
public class VaultController {

    private final VaultQueryService queries;
    private final VaultSyncService sync;

    public VaultController(VaultQueryService queries, VaultSyncService sync) {
        this.queries = queries;
        this.sync = sync;
    }

    @GetMapping
    public PageResponse<NoteSummary> list(@RequestParam(required = false) VaultNoteKind kind,
                                          @RequestParam(required = false) String ticker,
                                          @RequestParam(name = "q", required = false) String query,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return queries.list(kind, ticker, query, page, size);
    }

    @GetMapping("/overview")
    public VaultOverview overview() {
        return queries.overview();
    }

    @GetMapping("/{id}")
    public NoteDetail get(@PathVariable UUID id) {
        return queries.get(id);
    }

    /** Reads the notes folder again: adds new notes, updates changed ones and removes deleted ones. */
    @PostMapping("/sync")
    public SyncResult sync() {
        return sync.sync();
    }
}
