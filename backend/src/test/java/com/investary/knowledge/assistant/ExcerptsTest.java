package com.investary.knowledge.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The citation excerpt: verbatim text, starting at the line that names the most question terms, within the length cap. */
class ExcerptsTest {

    @Test
    void shortContentIsShownWhole() {
        assertThat(Excerpts.best("FPT tăng trưởng.\nDòng hai.", List.of("fpt"), 100)).isEqualTo("FPT tăng trưởng.\nDòng hai.");
    }

    @Test
    void startsAtTheLineWithMostTermsAndMarksTheSkippedStart() {
        String content = "Mở đầu chung về thị trường tuần này.\n"
                + "HPG được nhắc qua.\n"
                + "FPT và HPG đều tăng lợi nhuận quý ba.\n"
                + "Dòng tiếp theo.\n"
                + "Dòng cuối cùng rất dài ".repeat(5);

        String excerpt = Excerpts.best(content, List.of("fpt", "hpg"), 60);

        assertThat(excerpt).startsWith("…FPT và HPG đều tăng lợi nhuận quý ba.\nDòng tiếp theo.");
        assertThat(excerpt.length()).isLessThanOrEqualTo(61);
    }

    @Test
    void theFirstLineWinsTiesAndIsNotPrefixed() {
        String content = "Không có mã nào ở đây cả, chỉ là phần mở đầu khá dài của tài liệu.\nCũng không có mã.";

        assertThat(Excerpts.best(content, List.of("vnm"), 40)).doesNotStartWith("…").startsWith("Không có mã nào");
    }

    @Test
    void anOverlongLineIsCutAtAWordBoundaryOrHard() {
        String words = "FPT " + "doanh thu tăng ".repeat(20);
        String cut = Excerpts.best(words, List.of("fpt"), 50);
        assertThat(cut).endsWith("…").hasSizeLessThanOrEqualTo(50);
        assertThat(cut.charAt(cut.length() - 2)).isNotEqualTo(' ');

        String noSpaces = "FPT" + "x".repeat(200);
        String hard = Excerpts.best(noSpaces, List.of("fpt"), 50);
        assertThat(hard).hasSize(50).endsWith("…");
    }

    @Test
    void termsMatchWholeFoldedWordsOnly() {
        String content = "Dòng một nói về FPTS, không phải mã kia, và còn rất nhiều chữ khác nữa.\nDòng hai: Fpt công bố kết quả.";

        assertThat(Excerpts.best(content, List.of("fpt"), 40)).startsWith("…Dòng hai: Fpt công bố kết quả.");
    }
}
