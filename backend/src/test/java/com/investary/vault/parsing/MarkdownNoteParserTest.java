package com.investary.vault.parsing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.investary.vault.domain.VaultNoteKind;

class MarkdownNoteParserTest {

    @Test
    void dailyNoteIsSplitOnLevelTwoHeadingsAndDatedByFrontMatter() {
        ParsedNote note = MarkdownNoteParser.parse("daily/2026/10/2026-10-24.md", fixture("daily/2026/10/2026-10-24.md"));

        assertThat(note.kind()).isEqualTo(VaultNoteKind.DAILY);
        assertThat(note.title()).isEqualTo("2026-10-24 (Thứ Sáu)");
        assertThat(note.ticker()).isNull();
        assertThat(note.noteDate()).isEqualTo(LocalDate.parse("2026-10-24"));
        // The empty "Quyết định của mình" section is an unfilled placeholder and is dropped.
        assertThat(note.sections()).extracting(NoteSection::label).containsExactly("Thị trường chung", "Khuyến nghị");
        assertThat(note.sections()).allSatisfy(section -> assertThat(section.date()).isEqualTo(LocalDate.parse("2026-10-24")));
        assertThat(note.sections().getFirst().blocks()).containsExactly(
                "- VN-Index +0,50% (+8,50 điểm) → 1.700,00, phiên giả lập cho kiểm thử.",
                "- Khối ngoại: mua ròng 100 tỷ. → xuat-khau-gia-lap");
        assertThat(note.entryCount()).isEqualTo(2);
    }

    @Test
    void tickerNoteIsSplitIntoDatedEntries() {
        ParsedNote note = MarkdownNoteParser.parse("tickers/QQX.md", fixture("tickers/QQX.md"));

        assertThat(note.kind()).isEqualTo(VaultNoteKind.TICKER);
        assertThat(note.ticker()).isEqualTo("QQX");
        assertThat(note.title()).isEqualTo("QQX: Công ty Giả lập QQX (HOSE)");
        assertThat(note.noteDate()).isEqualTo(LocalDate.parse("2026-11-05"));
        assertThat(note.sections()).extracting(NoteSection::label).containsExactly(
                MarkdownNoteParser.INTRO_LABEL, "2026-10-24: Khuyến nghị trong bản tin", "2026-11-05: Kết quả quý 3");
        assertThat(note.sections()).extracting(NoteSection::date)
                .containsExactly(null, LocalDate.parse("2026-10-24"), LocalDate.parse("2026-11-05"));
        assertThat(note.entryCount()).isEqualTo(2);

        NoteSection first = note.sections().get(1);
        assertThat(first.blocks()).containsExactly(
                "- Nhà môi giới A: Chờ mua (2026-10-24). Chờ giá về vùng hỗ trợ.",
                "- Luận điểm:\n  - Biên gộp tăng nhờ dây chuyền lò hơi mới.\n  - Đơn hàng xuất khẩu kín đến quý 2.",
                "- Nguồn: Báo cáo QQX · bản tin 24/10/2026");

        // A filled decision stays, with its heading; an empty one is dropped.
        assertThat(note.sections().get(2).blocks()).containsExactly(
                "- Lợi nhuận quý 3 tăng 25% so với cùng kỳ; dây chuyền lò hơi chạy ổn định.",
                "Quyết định của mình:",
                "- Giữ nguyên, chờ báo cáo năm.");
    }

    @Test
    void themeNoteKeepsSubHeadingsAsText() {
        ParsedNote note = MarkdownNoteParser.parse("themes/xuat-khau-gia-lap.md", fixture("themes/xuat-khau-gia-lap.md"));

        assertThat(note.kind()).isEqualTo(VaultNoteKind.THEME);
        assertThat(note.title()).isEqualTo("Xuất khẩu giả lập");
        NoteSection entry = note.sections().getLast();
        assertThat(entry.label()).isEqualTo("2026-10-24: Thuế đối ứng giả lập");
        assertThat(entry.text()).isEqualTo("""
                Diễn biến:
                - Thuế suất giả lập tối đa 35%, có thể giảm về 20% nếu ký hiệp định.
                - Liên quan: QQX""");
    }

    @Test
    void cleansWikilinksLinksAndEmphasis() {
        assertThat(MarkdownNoteParser.clean("[[invest/daily/2026/12/2026-12-01\\|2026-12-01]] and [[invest/tickers/FPT]]"))
                .isEqualTo("2026-12-01 and FPT");
        assertThat(MarkdownNoteParser.clean("**Bold** `code` [PDF](https://example.invalid/a.pdf)")).isEqualTo("Bold code PDF");
    }

    @Test
    void dailyNoteWithoutFrontMatterTakesTheDateFromItsFileName() {
        ParsedNote note = MarkdownNoteParser.parse("daily/2026/11/2026-11-03.md", "## Vĩ mô\n- Tỷ giá ổn định.\n");

        assertThat(note.noteDate()).isEqualTo(LocalDate.parse("2026-11-03"));
        assertThat(note.title()).isEqualTo("2026-11-03");
    }

    @Test
    void rejectsFilesOutsideTheNoteFoldersAndTickerFilesThatAreNotTickers() {
        assertThatThrownBy(() -> MarkdownNoteParser.parse("reports/index.md", "# Index"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MarkdownNoteParser.parse("tickers/not-a-ticker.md", "# X"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sourceTextNeverContainsMarkup() {
        ParsedNote note = MarkdownNoteParser.parse("themes/t.md", "<!-- hidden -->\n# T\n\n### 2026-01-02: A\n- x <!-- y -->\n\n---\n");

        assertThat(note.sections()).singleElement().satisfies(section -> {
            assertThat(section.text()).isEqualTo("- x");
            assertThat(section.date()).isEqualTo(LocalDate.parse("2026-01-02"));
        });
    }

    static String fixture(String path) {
        try (InputStream in = MarkdownNoteParserTest.class.getResourceAsStream("/notes/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
