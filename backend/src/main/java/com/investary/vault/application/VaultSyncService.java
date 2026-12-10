package com.investary.vault.application;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.investary.common.tx.AfterCommit;
import com.investary.common.util.Hashing;
import com.investary.vault.application.VaultViews.SyncResult;
import com.investary.vault.parsing.MarkdownNoteParser;
import com.investary.vault.parsing.ParsedNote;
import com.investary.vault.persistence.VaultNoteStore;
import com.investary.vault.persistence.VaultNoteStore.Stored;
import com.investary.vault.persistence.VaultNoteStore.Values;
import com.investary.vault.storage.VaultFiles;
import com.investary.vault.storage.VaultFiles.Listing;
import com.investary.vault.storage.VaultFiles.NoteFile;

/**
 * Makes {@code vault_notes} match the notes folder: new files are added, changed files (by content hash) updated, and
 * rows whose file is gone removed. Running it again with no file changes writes nothing. When the folder does not exist
 * nothing is removed, so a wrong setting cannot wipe the notes. Only counts and ids are logged, never note text.
 */
@Service
public class VaultSyncService {

    private static final Logger log = LoggerFactory.getLogger(VaultSyncService.class);

    private final VaultFiles files;
    private final VaultNoteStore store;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final ReentrantLock lock = new ReentrantLock();

    public VaultSyncService(VaultFiles files, VaultNoteStore store, ApplicationEventPublisher events, TransactionTemplate transactions) {
        this.files = files;
        this.store = store;
        this.events = events;
        this.transactions = transactions;
    }

    public SyncResult sync() {
        lock.lock();
        try {
            if (!files.rootExists()) {
                log.warn("Notes sync skipped: the notes folder does not exist");
                return new SyncResult(false, 0, 0, 0, 0, 0, 0, 0);
            }
            Listing listing = files.list();
            Map<String, Parsed> parsed = new HashMap<>();
            int invalid = 0;
            for (NoteFile file : listing.files()) {
                byte[] bytes = files.read(file);
                try {
                    String content = decode(bytes);
                    parsed.put(file.relativePath(), new Parsed(MarkdownNoteParser.parse(file.relativePath(), content), content,
                            Hashing.sha256(bytes)));
                } catch (CharacterCodingException | IllegalArgumentException e) {
                    invalid++;
                }
            }
            int skipped = listing.skipped();
            int scanned = listing.files().size() + skipped;
            int invalidCount = invalid;
            SyncResult result = transactions.execute(status -> apply(parsed, scanned, skipped, invalidCount));
            log.info("Notes sync done scanned={} added={} updated={} unchanged={} removed={} skipped={} invalid={}",
                    result.scanned(), result.added(), result.updated(), result.unchanged(), result.removed(), result.skipped(),
                    result.invalid());
            return result;
        } finally {
            lock.unlock();
        }
    }

    private SyncResult apply(Map<String, Parsed> parsed, int scanned, int skipped, int invalid) {
        Map<String, Stored> stored = store.stored();
        List<UUID> changed = new ArrayList<>();
        int added = 0;
        int updated = 0;
        int unchanged = 0;
        for (Map.Entry<String, Parsed> entry : parsed.entrySet()) {
            Parsed note = entry.getValue();
            Stored existing = stored.get(entry.getKey());
            if (existing == null) {
                UUID id = UUID.randomUUID();
                store.insert(id, entry.getKey(), note.values());
                changed.add(id);
                added++;
            } else if (!existing.contentSha256().equals(note.sha256())) {
                store.update(existing.id(), note.values());
                changed.add(existing.id());
                updated++;
            } else {
                unchanged++;
            }
        }
        // Files that are gone, or no longer valid notes, lose their row (and, by cascade, their index).
        Set<String> keep = new HashSet<>(parsed.keySet());
        List<UUID> removed = stored.entrySet().stream().filter(e -> !keep.contains(e.getKey())).map(e -> e.getValue().id()).toList();
        store.delete(removed);
        if (!changed.isEmpty()) {
            NotesChangedEvent event = new NotesChangedEvent(changed);
            AfterCommit.run(() -> events.publishEvent(event));
        }
        return new SyncResult(true, scanned, added, updated, unchanged, removed.size(), skipped, invalid);
    }

    private static String decode(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    private record Parsed(ParsedNote note, String content, String sha256) {

        Values values() {
            return new Values(note.kind(), note.title(), note.ticker(), note.noteDate(), content, sha256, note.entryCount());
        }
    }
}
