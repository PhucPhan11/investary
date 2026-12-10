package com.investary.vault.application;

import java.util.List;
import java.util.UUID;

/**
 * Published after commit when a sync added or changed notes, so their index can be refreshed. Deleted notes need no
 * event: their index rows go with them ({@code ON DELETE CASCADE}).
 *
 * @param noteIds added or changed notes
 */
public record NotesChangedEvent(List<UUID> noteIds) {

    public NotesChangedEvent {
        noteIds = List.copyOf(noteIds);
    }
}
