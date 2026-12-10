package com.investary.vault.parsing;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.investary.vault.domain.VaultNoteKind;

/**
 * Turns one markdown note into dated sections of plain text. Pure and deterministic.
 * <ul>
 *   <li>The kind comes from the top-level folder ({@code daily/}, {@code tickers/}, {@code themes/}), the title from the
 *       first {@code #} heading, the ticker from a {@code tickers/} file name.</li>
 *   <li>Daily notes are split on {@code ##} headings and dated by the {@code date:} front matter (or the file name).</li>
 *   <li>Ticker and theme notes are append-only logs: each {@code ###} (or {@code ##}) heading is one dated entry, such
 *       as {@code ### [[invest/daily/2026/12/2026-12-07|2026-12-07]]: VCB chào bán riêng lẻ}.</li>
 *   <li>Wikilinks become their alias (or last path segment), links their text; bold markers, inline code marks, HTML
 *       comments and rules are removed. Empty "Quyết định của mình" placeholders are dropped; filled ones stay.</li>
 * </ul>
 * The result is plain text: nothing is rendered as HTML.
 */
public final class MarkdownNoteParser {

    /** Section label for the text before the first heading. */
    public static final String INTRO_LABEL = "Giới thiệu";

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern FRONT_MATTER_DATE = Pattern.compile("(?m)^date:\\s*[\"']?(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern WIKILINK = Pattern.compile("\\[\\[([^\\]|\\\\]+)(?:\\\\?\\|([^\\]]+))?]]");
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern HTML_COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern EMPHASIS = Pattern.compile("\\*\\*|__|`");
    private static final Pattern RULE = Pattern.compile("^\\s*([-*_])(\\s*\\1){2,}\\s*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^([-*+]|\\d+[.)])(\\s+|$)");
    private static final Pattern EMPTY_ITEM = Pattern.compile("^([-*+]|\\d+[.)])?\\s*$");
    private static final Pattern DECISION_PLACEHOLDER = Pattern.compile("(?iu)^(?:[-*+]\\s*)?quyết định của mình\\s*:?\\s*$");
    private static final Pattern TICKER = Pattern.compile("[A-Z0-9]{2,10}");

    private MarkdownNoteParser() {
    }

    /**
     * @param relativePath path below the notes root with forward slashes, e.g. {@code tickers/FPT.md}
     * @throws IllegalArgumentException when the path is not in a known folder or a ticker file name is not a ticker
     */
    public static ParsedNote parse(String relativePath, String markdown) {
        VaultNoteKind kind = VaultNoteKind.ofPath(relativePath)
                .orElseThrow(() -> new IllegalArgumentException("Not in a notes folder (daily, tickers, themes)"));
        String stem = stem(relativePath);
        String ticker = null;
        if (kind == VaultNoteKind.TICKER) {
            ticker = stem.toUpperCase(Locale.ROOT);
            if (!TICKER.matcher(ticker).matches()) {
                throw new IllegalArgumentException("A ticker note's file name must be a ticker");
            }
        }

        String text = markdown.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        String frontMatter = "";
        if (text.startsWith("---\n")) {
            int end = text.indexOf("\n---", 4);
            if (end > 0) {
                frontMatter = text.substring(4, end);
                int next = text.indexOf('\n', end + 4);
                text = next < 0 ? "" : text.substring(next + 1);
            }
        }
        text = HTML_COMMENT.matcher(text).replaceAll("");

        LocalDate frontMatterDate = firstDate(FRONT_MATTER_DATE.matcher(frontMatter)).orElse(null);
        LocalDate fileDate = firstDate(ISO_DATE.matcher(stem)).orElse(null);
        LocalDate dailyDate = frontMatterDate != null ? frontMatterDate : fileDate;
        int splitLevel = kind == VaultNoteKind.DAILY ? 2 : 3;

        String title = null;
        List<Builder> sections = new ArrayList<>();
        Builder current = new Builder(INTRO_LABEL, kind == VaultNoteKind.DAILY ? dailyDate : null);
        sections.add(current);
        for (String raw : text.split("\n", -1)) {
            Matcher heading = HEADING.matcher(raw.strip());
            if (heading.matches()) {
                int level = heading.group(1).length();
                String label = clean(heading.group(2));
                if (level == 1 && title == null) {
                    title = label;
                    continue;
                }
                if (level >= 2 && level <= splitLevel && !label.isEmpty()) {
                    LocalDate date = kind == VaultNoteKind.DAILY ? dailyDate : firstDate(ISO_DATE.matcher(label)).orElse(null);
                    current = new Builder(label, date);
                    sections.add(current);
                    continue;
                }
                current.endBlock();
                current.line(label, false);
                continue;
            }
            if (RULE.matcher(raw).matches()) {
                current.endBlock();
                continue;
            }
            if (raw.isBlank()) {
                current.endBlock();
                continue;
            }
            boolean indented = Character.isWhitespace(raw.charAt(0));
            String line = clean(raw.strip());
            if (EMPTY_ITEM.matcher(line).matches()) {
                continue;
            }
            current.line(line, indented);
        }

        List<NoteSection> result = new ArrayList<>();
        for (Builder section : sections) {
            section.endBlock();
            List<String> blocks = new ArrayList<>(section.blocks);
            // A decision heading with nothing after it is an unfilled placeholder.
            while (!blocks.isEmpty() && DECISION_PLACEHOLDER.matcher(blocks.getLast()).matches()) {
                blocks.removeLast();
            }
            if (!blocks.isEmpty()) {
                result.add(new NoteSection(section.label, section.date, List.copyOf(blocks)));
            }
        }

        if (title == null || title.isBlank()) {
            title = kind == VaultNoteKind.TICKER ? ticker : stem;
        }
        LocalDate noteDate = kind == VaultNoteKind.DAILY ? dailyDate
                : result.stream().map(NoteSection::date).filter(d -> d != null).max(LocalDate::compareTo).orElse(frontMatterDate);
        return new ParsedNote(kind, title, ticker, noteDate, List.copyOf(result));
    }

    /** Markdown inline syntax to plain text. */
    static String clean(String line) {
        String value = WIKILINK.matcher(line).replaceAll(match -> {
            String alias = match.group(2);
            String target = match.group(1).strip();
            String shown = alias != null && !alias.isBlank() ? alias.strip() : target.substring(target.lastIndexOf('/') + 1);
            return Matcher.quoteReplacement(shown);
        });
        value = LINK.matcher(value).replaceAll(match -> Matcher.quoteReplacement(match.group(1).strip()));
        value = EMPHASIS.matcher(value).replaceAll("");
        return value.strip();
    }

    private static Optional<LocalDate> firstDate(Matcher matcher) {
        while (matcher.find()) {
            try {
                return Optional.of(LocalDate.parse(matcher.group(1)));
            } catch (DateTimeParseException e) {
                // not a real date, keep looking
            }
        }
        return Optional.empty();
    }

    private static String stem(String relativePath) {
        String name = relativePath.substring(relativePath.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static final class Builder {
        private final String label;
        private final LocalDate date;
        private final List<String> blocks = new ArrayList<>();
        private StringBuilder block;

        Builder(String label, LocalDate date) {
            this.label = label;
            this.date = date;
        }

        /** A top-level list item starts a new block; indented lines and wrapped text continue the current one. */
        void line(String line, boolean indented) {
            if (line.isEmpty()) {
                return;
            }
            boolean startsBlock = LIST_ITEM.matcher(line).find() || DECISION_PLACEHOLDER.matcher(line).matches();
            if (block != null && (indented || !startsBlock)) {
                block.append('\n').append(indented ? "  " : "").append(line);
                return;
            }
            endBlock();
            block = new StringBuilder(line);
        }

        void endBlock() {
            if (block != null) {
                blocks.add(block.toString());
                block = null;
            }
        }
    }
}
