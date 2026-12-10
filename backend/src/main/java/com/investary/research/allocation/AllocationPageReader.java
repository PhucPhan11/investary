package com.investary.research.allocation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

/**
 * Reads page 1 of a PDF as positioned text segments. Runs on the same line whose gap is smaller than
 * {@link #JOIN_GAP} are joined (letter-spaced headings such as "K H U Y Ế N N G H Ị" become one segment); larger gaps
 * keep segments apart, so two columns or two chart labels never merge.
 */
@Component
public class AllocationPageReader {

    static final double SAME_LINE = 2.0;
    static final double JOIN_GAP = 4.0;
    /** Gaps at least this wide between joined runs are a word space; narrower ones are letter spacing. */
    static final double WORD_GAP = 2.0;

    /**
     * @return the segments of page 1, top to bottom and left to right; empty for a PDF without text
     * @throws IOException when the bytes are not a readable PDF
     */
    public List<PageText> firstPage(byte[] pdf) throws IOException {
        List<PageText> runs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.getNumberOfPages() == 0) {
                return List.of();
            }
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    if (text.isBlank() || positions.isEmpty()) {
                        return;
                    }
                    TextPosition first = positions.getFirst();
                    TextPosition last = positions.getLast();
                    runs.add(new PageText(text.strip(), first.getXDirAdj(), last.getXDirAdj() + last.getWidthDirAdj(),
                            first.getYDirAdj()));
                }
            };
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            stripper.setSortByPosition(true);
            stripper.getText(document);
        }
        return merge(runs);
    }

    /** Joins runs on the same line that are (almost) touching. */
    static List<PageText> merge(List<PageText> runs) {
        List<PageText> sorted = new ArrayList<>(runs);
        sorted.sort(Comparator.comparingDouble(PageText::y).thenComparingDouble(PageText::x0));
        List<List<PageText>> lines = new ArrayList<>();
        for (PageText run : sorted) {
            List<PageText> line = lines.isEmpty() ? null : lines.getLast();
            if (line != null && Math.abs(line.getFirst().y() - run.y()) <= SAME_LINE) {
                line.add(run);
            } else {
                lines.add(new ArrayList<>(List.of(run)));
            }
        }
        List<PageText> segments = new ArrayList<>();
        for (List<PageText> line : lines) {
            line.sort(Comparator.comparingDouble(PageText::x0));
            PageText current = null;
            for (PageText run : line) {
                if (current != null && run.x0() - current.x1() < JOIN_GAP) {
                    String joiner = run.x0() - current.x1() >= WORD_GAP ? " " : "";
                    current = new PageText(current.text() + joiner + run.text(), current.x0(), Math.max(current.x1(), run.x1()),
                            current.y());
                } else {
                    if (current != null) {
                        segments.add(current);
                    }
                    current = run;
                }
            }
            if (current != null) {
                segments.add(current);
            }
        }
        return segments;
    }
}
