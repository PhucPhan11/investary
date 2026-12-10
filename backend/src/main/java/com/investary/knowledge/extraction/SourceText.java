package com.investary.knowledge.extraction;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import com.investary.knowledge.KnowledgeSourceType;

/**
 * A source ready for chunking: its citation metadata plus extracted text.
 *
 * @param sourceId     document id or email id
 * @param title        document file name (without extension) or email subject
 * @param publishedOn  publication date, or the date the email was sent; see {@code dateBasis}
 * @param dateBasis    where {@code publishedOn} comes from; {@code null} when there is no date
 * @param sourceTicker ticker entered by the user for a document, or the ticker of a ticker note; never guessed from text
 * @param sectionDates dates of individual sections (the dated entries of a note); a chunk of such a section takes that
 *                     date instead of {@code publishedOn}
 */
public record SourceText(KnowledgeSourceType type, UUID sourceId, String title, String brokerage, LocalDate publishedOn,
                         DateBasis dateBasis, String sourceTicker, ExtractedText text, Map<String, LocalDate> sectionDates) {

    public SourceText {
        sectionDates = sectionDates == null ? Map.of() : Map.copyOf(sectionDates);
    }

    public SourceText(KnowledgeSourceType type, UUID sourceId, String title, String brokerage, LocalDate publishedOn,
                      DateBasis dateBasis, String sourceTicker, ExtractedText text) {
        this(type, sourceId, title, brokerage, publishedOn, dateBasis, sourceTicker, text, Map.of());
    }

    /** The date of a chunk in {@code section}: the section's own date, else the source date. */
    public LocalDate dateOf(String section) {
        return section == null ? publishedOn : sectionDates.getOrDefault(section, publishedOn);
    }

    public enum DateBasis {
        /** Publication date from document metadata. */
        PUBLISHED,
        /** Sent date of the email (or of the earliest email that linked the report). */
        EMAIL_SENT,
        /** Date of the personal-note entry (the daily note's date or the dated heading of an entry). */
        NOTE_ENTRY
    }
}
