package com.investary.vault.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Kinds of personal note, taken from the top-level folder of the notes root.
 */
public enum VaultNoteKind {
    /** {@code daily/YYYY/MM/YYYY-MM-DD.md}: one market diary entry per trading day. */
    DAILY("daily"),
    /** {@code tickers/<TICKER>.md}: one append-only file per stock. */
    TICKER("tickers"),
    /** {@code themes/<kebab-case>.md}: one append-only file per sector or macro theme. */
    THEME("themes");

    private final String folder;

    VaultNoteKind(String folder) {
        this.folder = folder;
    }

    public String folder() {
        return folder;
    }

    /** The kind whose folder is the first segment of {@code relativePath} (forward slashes), if any. */
    public static Optional<VaultNoteKind> ofPath(String relativePath) {
        int slash = relativePath.indexOf('/');
        if (slash <= 0) {
            return Optional.empty();
        }
        String first = relativePath.substring(0, slash).toLowerCase(Locale.ROOT);
        for (VaultNoteKind kind : values()) {
            if (kind.folder.equals(first)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }
}
