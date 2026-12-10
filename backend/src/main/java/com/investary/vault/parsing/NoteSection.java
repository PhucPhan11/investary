package com.investary.vault.parsing;

import java.time.LocalDate;
import java.util.List;

/**
 * One section of a note: a {@code ##} section of a daily note, or one dated entry of a ticker or theme note.
 *
 * @param label  the cleaned heading, e.g. {@code "2026-12-07: VCB chào bán riêng lẻ"}
 * @param date   the entry's date, {@code null} for undated text such as a file's introduction
 * @param blocks plain-text blocks (a list item with its sub-items, or a paragraph), in order
 */
public record NoteSection(String label, LocalDate date, List<String> blocks) {

    public String text() {
        return String.join("\n", blocks);
    }
}
