package com.investary.notebook.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.assistant.EvidenceStatus;
import com.investary.knowledge.assistant.PromptBuilder.LabeledHit;
import com.investary.knowledge.search.ResearchAvailabilityService.SourceState;
import com.investary.knowledge.search.SearchHit;
import com.investary.notebook.application.NoteComposer.Composition;
import com.investary.notebook.application.NoteComposer.FaqContent;
import com.investary.notebook.application.NoteComposer.Rating;
import com.investary.notebook.application.NoteComposer.SummaryContent;
import com.investary.notebook.application.NoteComposer.ViewsContent;
import com.investary.notebook.application.NoteEvidenceCollector.NoteEvidence;
import com.investary.notebook.application.NoteEvidenceCollector.SourceGroup;
import com.investary.notebook.domain.NoteKind;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class NoteComposerTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private final SourceState tcbs = source(KnowledgeSourceType.DOCUMENT, "TCBS", LocalDate.parse("2026-10-20"));
    private final SourceState ssi = source(KnowledgeSourceType.EMAIL, "SSI", LocalDate.parse("2026-10-25"));
    private final NoteEvidence evidence = new NoteEvidence(
            List.of(labeled("S1", tcbs, "Khuyến nghị: Mua. Giá mục tiêu 80.000 đồng/cổ phiếu."),
                    labeled("S2", ssi, "SCS - Bán - Giá mục tiêu 60.000 đồng. Sản lượng hàng hóa dự báo giảm.")),
            List.of(new SourceGroup("G1", tcbs, List.of("S1")), new SourceGroup("G2", ssi, List.of("S2"))),
            List.of("Chỉ dùng 2 trong 3 nguồn phù hợp."));

    @Test
    void summaryKeepsOnlyCitedPointsAndDropsTradingInstructions() {
        Composition result = NoteComposer.compose(NoteKind.SUMMARY, null, node("""
                {"points": [
                  {"text": "TCBS khuyến nghị Mua với giá mục tiêu 80.000 đồng [S1]."},
                  {"text": "Một ý không có nguồn."},
                  {"text": "Nhà đầu tư nên mua SCS ngay [S1]."},
                  {"text": "Một nguồn không tồn tại [S9]."}
                ]}"""), evidence, Map.of());

        SummaryContent content = (SummaryContent) result.content();
        assertThat(content.points()).hasSize(1);
        assertThat(content.points().getFirst().labels()).containsExactly("S1");
        assertThat(result.status()).isEqualTo(EvidenceStatus.PARTIAL);
        assertThat(result.citedLabels()).containsExactly("S1");
        assertThat(result.limitations()).contains("Chỉ dùng 2 trong 3 nguồn phù hợp.")
                .anyMatch(l -> l.contains("lệnh giao dịch"))
                .anyMatch(l -> l.contains("không có trích dẫn hợp lệ"));
    }

    @Test
    void figuresMissingFromTheCitedSourceLowerTheStatus() {
        Composition result = NoteComposer.compose(NoteKind.SUMMARY, null, node("""
                {"points": [{"text": "TCBS đặt giá mục tiêu 95.000 đồng [S1]."}]}"""), evidence, Map.of());

        assertThat(result.status()).isNotEqualTo(EvidenceStatus.SUPPORTED);
    }

    @Test
    void consensusViewsMayCiteOnlyTheirOwnSourceAndRatingsComeFromStoredRecords() {
        Composition result = NoteComposer.compose(NoteKind.CONSENSUS, "SCS", node("""
                {"views": [
                  {"group": "G1", "view": "TCBS khuyến nghị Mua, giá mục tiêu 80.000 đồng [S2]."},
                  {"group": "g2", "view": "SSI khuyến nghị Bán, giá mục tiêu 60.000 đồng [S2]."},
                  {"group": "G7", "view": "Không có nhóm này [S1]."}
                ],
                 "agreements": [],
                 "disagreements": ["TCBS (Mua, 80.000) và SSI (Bán, 60.000) trái ngược nhau [S1, S2]."]}"""),
                evidence, Map.of(ssi.sourceId(), new Rating("Bán", "1. Khuyến nghị cổ phiếu")));

        ViewsContent content = (ViewsContent) result.content();
        assertThat(content.ticker()).isEqualTo("SCS");
        // G1 cited only another source's label, so its view was dropped and it had no stored rating either.
        assertThat(content.sources()).extracting(NoteComposer.SourceEntry::group).containsExactly("G2");
        NoteComposer.SourceEntry entry = content.sources().getFirst();
        assertThat(entry.rating()).isEqualTo("Bán");
        assertThat(entry.brokerage()).isEqualTo("SSI");
        assertThat(entry.dateBasis()).isEqualTo("EMAIL_SENT");
        assertThat(entry.view().labels()).containsExactly("S2");
        assertThat(content.disagreements()).hasSize(1);
        assertThat(result.citedLabels()).containsExactlyInAnyOrder("S1", "S2");
    }

    @Test
    void faqQuestionsLoseMarkersAndUncitedAnswersAreDropped() {
        Composition result = NoteComposer.compose(NoteKind.FAQ, null, node("""
                {"items": [
                  {"question": "Giá mục tiêu của TCBS? [S1]", "answer": "TCBS đặt giá mục tiêu 80.000 đồng [S1]."},
                  {"question": "Câu hỏi không có câu trả lời có nguồn?", "answer": "Không rõ."},
                  {"question": "Có nên bán ra không?", "answer": "Theo SSI, Bán [S2]."}
                ]}"""), evidence, Map.of());

        FaqContent content = (FaqContent) result.content();
        assertThat(content.items()).hasSize(1);
        assertThat(content.items().getFirst().question()).isEqualTo("Giá mục tiêu của TCBS?");
        assertThat(result.status()).isEqualTo(EvidenceStatus.PARTIAL);
    }

    @Test
    void nothingValidMeansInsufficient() {
        Composition result = NoteComposer.compose(NoteKind.SUMMARY, null, node("{\"points\": [\"Không có nguồn.\"]}"), evidence, Map.of());

        assertThat(result.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(((SummaryContent) result.content()).points()).isEmpty();
    }

    @Test
    void timelineIsOldestFirstAndFingerprintedSourcesAreOrdered() {
        List<SourceState> ordered = NoteEvidenceCollector.candidates(List.of(ssi, tcbs), NoteKind.TIMELINE, "SCS");
        assertThat(ordered).containsExactly(tcbs, ssi);
        assertThat(NoteEvidenceCollector.candidates(List.of(tcbs, ssi), NoteKind.CONSENSUS, "SCS")).containsExactly(ssi, tcbs);
        assertThat(NoteEvidenceCollector.candidates(List.of(tcbs, ssi), NoteKind.CONSENSUS, "FPT")).isEmpty();
    }

    @Test
    void groupListIsBuiltFromStoredMetadata() {
        assertThat(NotePrompts.groups(evidence.groups())).isEqualTo("G1: S1 (TCBS, 2026-10-20)\nG2: S2 (SSI, 2026-10-25)\n");
    }

    @Test
    void anEmptyNoteHasNoContentAndIsInsufficient() {
        for (NoteKind kind : NoteKind.values()) {
            Composition result = NoteComposer.empty(kind, "SCS", evidence);
            assertThat(result.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
            assertThat(result.limitations()).containsExactly("Chỉ dùng 2 trong 3 nguồn phù hợp.");
            assertThat(result.citedLabels()).isEmpty();
        }
        assertThat(NoteComposer.empty(NoteKind.SUMMARY, null, evidence).content()).isEqualTo(new SummaryContent(List.of()));
        assertThat(NoteComposer.empty(NoteKind.FAQ, null, evidence).content()).isEqualTo(new FaqContent(List.of()));
        assertThat(NoteComposer.empty(NoteKind.TIMELINE, "SCS", evidence).content())
                .isEqualTo(new ViewsContent("SCS", List.of(), List.of(), List.of()));
    }

    @Test
    void summariesAndFaqsAreCapped() {
        StringBuilder points = new StringBuilder("{\"points\": [\"\", ");
        StringBuilder faq = new StringBuilder("{\"items\": [{\"question\": \" [S1] \", \"answer\": \"x [S1]\"}, ");
        for (int i = 0; i < 10; i++) {
            points.append(i == 0 ? "" : ", ").append("\"TCBS khuyến nghị Mua [S1].\"");
            faq.append(i == 0 ? "" : ", ").append("{\"question\": \"Câu ").append(i).append("?\", \"answer\": \"TCBS khuyến nghị Mua [S1].\"}");
        }

        Composition summary = NoteComposer.compose(NoteKind.SUMMARY, null, node(points.append("]}").toString()), evidence, Map.of());
        Composition questions = NoteComposer.compose(NoteKind.FAQ, null, node(faq.append("]}").toString()), evidence, Map.of());

        assertThat(((SummaryContent) summary.content()).points()).hasSize(NoteComposer.MAX_POINTS);
        assertThat(summary.status()).isEqualTo(EvidenceStatus.SUPPORTED);
        assertThat(((FaqContent) questions.content()).items()).hasSize(NoteComposer.MAX_FAQ)
                .allSatisfy(item -> assertThat(item.question()).startsWith("Câu "));
    }

    @Test
    void faqQuestionsPhrasedAsTradingInstructionsAreDropped() {
        Composition result = NoteComposer.compose(NoteKind.FAQ, null, node("""
                {"items": [{"question": "Có nên mua thêm SCS không?", "answer": "TCBS khuyến nghị Mua [S1]."}]}"""), evidence, Map.of());

        assertThat(((FaqContent) result.content()).items()).isEmpty();
        assertThat(result.limitations()).anyMatch(l -> l.startsWith("Câu hỏi gợi ý: đã bỏ một câu hỏi"));
        assertThat(result.status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
    }

    @Test
    void consensusShowsStoredRatingsWithoutAViewSortedByBrokerageThenNewest() {
        SourceState note = new SourceState(KnowledgeSourceType.NOTE, UUID.randomUUID(), UUID.randomUUID(), "SCS", null, null, null, null,
                Instant.parse("2026-10-26T00:00:00Z"), "SCS", List.of("SCS"), "INDEXED", "sha-note");
        SourceState undatedEmail = new SourceState(KnowledgeSourceType.EMAIL, UUID.randomUUID(), UUID.randomUUID(), "Bản tin", "SSI", null,
                null, Instant.parse("2026-10-22T02:00:00Z"), Instant.parse("2026-10-26T00:00:00Z"), "SCS", List.of("SCS"), "INDEXED", "sha-x");
        NoteEvidence three = new NoteEvidence(
                List.of(labeled("S1", tcbs, "TCBS khuyến nghị Mua."), labeled("S2", ssi, "SSI khuyến nghị Bán."),
                        labeled("S3", note, "Ghi chú: theo dõi SCS."), labeled("S4", undatedEmail, "Bản tin cũ.")),
                List.of(new SourceGroup("G1", tcbs, List.of("S1")), new SourceGroup("G2", ssi, List.of("S2")),
                        new SourceGroup("G3", note, List.of("S3")), new SourceGroup("G4", undatedEmail, List.of("S4"))),
                List.of());
        StringBuilder agreements = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            agreements.append(i == 0 ? "" : ", ").append("{\"text\": \"Hai nguồn cùng theo dõi SCS [S1, S2].\"}");
        }

        Composition result = NoteComposer.compose(NoteKind.CONSENSUS, "SCS", node("""
                {"views": [{"group": "G3", "view": "Bạn ghi chú theo dõi SCS [S3]."},
                           {"group": "G1", "view": "TCBS khuyến nghị Mua [S1]."}],
                 "agreements": [%s],
                 "disagreements": ["Nên bán SCS [S1]."]}""".formatted(agreements)),
                three, Map.of(ssi.sourceId(), new Rating("Bán", "Bảng khuyến nghị"), undatedEmail.sourceId(), new Rating("Nắm giữ", "Mục 2")));

        ViewsContent content = (ViewsContent) result.content();
        // G2 and G4 have no view but a stored rating; SSI's newer email comes first; the note (no brokerage) sorts last.
        assertThat(content.sources()).extracting(NoteComposer.SourceEntry::group).containsExactly("G2", "G4", "G1", "G3");
        assertThat(content.sources().get(0).view()).isNull();
        assertThat(content.sources().get(1).dateBasis()).isEqualTo("EMAIL_SENT");
        assertThat(content.sources().get(3).view().labels()).containsExactly("S3");
        assertThat(content.agreements()).hasSize(NoteComposer.MAX_COMPARISONS);
        assertThat(content.disagreements()).as("a trading instruction is dropped").isEmpty();
        assertThat(result.status()).isEqualTo(EvidenceStatus.PARTIAL);
    }

    @Test
    void timelineHasNoComparisonsAndTheDateBasisFallsBackToTheImport() {
        SourceState imported = new SourceState(KnowledgeSourceType.DOCUMENT, UUID.randomUUID(), UUID.randomUUID(), "Không ngày", null, null,
                "PUBLISHED", null, Instant.parse("2026-10-26T00:00:00Z"), "SCS", List.of("SCS"), "INDEXED", "sha-i");
        NoteEvidence one = new NoteEvidence(List.of(labeled("S1", imported, "SCS báo cáo.")),
                List.of(new SourceGroup("G1", imported, List.of("S1"))), List.of());

        Composition result = NoteComposer.compose(NoteKind.TIMELINE, "SCS", node("""
                {"views": [{"group": "G1", "view": "Nguồn nói về SCS [S1]."}], "agreements": ["x [S1]"]}"""), one, Map.of());

        ViewsContent content = (ViewsContent) result.content();
        assertThat(content.agreements()).isEmpty();
        assertThat(content.sources().getFirst().dateBasis()).isEqualTo("IMPORTED");
        assertThat(NoteComposer.dateBasis(tcbs)).isEqualTo("PUBLISHED");
    }

    private JsonNode node(String value) {
        return json.readTree(value);
    }

    private static SourceState source(KnowledgeSourceType type, String brokerage, LocalDate published) {
        return new SourceState(type, UUID.randomUUID(), UUID.randomUUID(), brokerage + " SCS", brokerage, published,
                type == KnowledgeSourceType.EMAIL ? "EMAIL_SENT" : "PUBLISHED",
                type == KnowledgeSourceType.EMAIL ? Instant.parse("2026-10-25T02:00:00Z") : null, Instant.parse("2026-10-26T00:00:00Z"),
                "SCS", List.of("SCS"), "INDEXED", "sha-" + brokerage);
    }

    private static LabeledHit labeled(String label, SourceState source, String content) {
        return new LabeledHit(label, new SearchHit(UUID.randomUUID(), source.knowledgeSourceId(), source.sourceType(), source.sourceId(),
                source.title(), source.brokerage(), source.publishedOn(), source.dateBasis(), 1, 1, null, 0, content, List.of("SCS"), "SCS",
                null, null, source.sentAt(), null, 0, EnumSet.noneOf(SearchHit.MatchType.class)));
    }
}
