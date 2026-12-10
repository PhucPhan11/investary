package com.investary.vault.application;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.investary.common.error.ApiException;
import com.investary.common.error.ErrorCode;

/**
 * Expected failures of personal notes.
 */
public final class VaultExceptions {

    private VaultExceptions() {
    }

    public static class VaultNoteNotFoundException extends ApiException {
        public VaultNoteNotFoundException(UUID id) {
            super(HttpStatus.NOT_FOUND, ErrorCode.VAULT_NOTE_NOT_FOUND, "Note not found", "Personal note " + id + " was not found");
        }
    }
}
