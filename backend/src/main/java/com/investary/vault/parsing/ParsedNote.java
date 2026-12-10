package com.investary.vault.parsing;

import java.time.LocalDate;
import java.util.List;

import com.investary.vault.domain.VaultNoteKind;

/**
 * A parsed personal note.
 *
 * @param ticker   the stock of a {@code tickers/} note, {@code null} otherwise
 * @param noteDate the daily note's date, or the date of the newest dated entry of a ticker or theme note
 * @param sections non-empty sections in file order
 */
public record ParsedNote(VaultNoteKind kind, String title, String ticker, LocalDate noteDate, List<NoteSection> sections) {

    /** Number of dated sections: trading-day sections of a daily note, or dated entries of a ticker or theme note. */
    public int entryCount() {
        return (int) sections.stream().filter(section -> section.date() != null).count();
    }
}
