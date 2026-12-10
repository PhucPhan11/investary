package com.investary.research.allocation;

/**
 * A piece of text on a PDF page with its position (PDF points, origin top-left): one line segment, made of the runs on
 * the same line that are close together, so letter-spaced headings come out as one segment.
 *
 * @param x0 left edge
 * @param x1 right edge
 * @param y  baseline from the top of the page
 */
public record PageText(String text, double x0, double x1, double y) {

    public double centre() {
        return (x0 + x1) / 2;
    }
}
