package com.investary.knowledge.index;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.investary.knowledge.KnowledgeProperties;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.vault.application.NotesChangedEvent;

/**
 * Re-queues personal notes whose content changed in a sync (new ones are also picked up by the regular reconcile). Runs
 * after the sync committed and never fails it: a note that cannot be queued now is queued by a later reindex.
 */
@Component
class NoteIndexListener {

    private static final Logger log = LoggerFactory.getLogger(NoteIndexListener.class);

    private final KnowledgeIndexQueue queue;
    private final KnowledgeProperties properties;

    NoteIndexListener(KnowledgeIndexQueue queue, KnowledgeProperties properties) {
        this.queue = queue;
        this.properties = properties;
    }

    @EventListener
    void onNotesChanged(NotesChangedEvent event) {
        if (!properties.autoIndex()) {
            return;
        }
        int queued = 0;
        for (UUID id : event.noteIds()) {
            try {
                queue.request(KnowledgeSourceType.NOTE, id, properties.worker().maxAttempts());
                queued++;
            } catch (RuntimeException e) {
                log.warn("Could not queue note for indexing noteId={}: {}", id, e.getClass().getSimpleName());
            }
        }
        log.info("Queued {} changed note(s) for indexing", queued);
    }
}
