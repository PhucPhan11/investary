package com.investary.intelligence.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.investary.intelligence.IntelligenceTestData;
import com.investary.intelligence.application.BriefComposer.Composition;
import com.investary.intelligence.application.BriefEvidenceCollector.AssessmentRef;
import com.investary.intelligence.application.BriefEvidenceCollector.BriefEvidence;
import com.investary.intelligence.application.BriefEvidenceCollector.Entry;
import com.investary.intelligence.application.BriefValidator.Review;
import com.investary.intelligence.application.BriefViews.BriefItem;
import com.investary.intelligence.application.BriefViews.BriefSection;
import com.investary.intelligence.application.BriefViews.Limitation;
import com.investary.intelligence.domain.BriefItemKind;
import com.investary.intelligence.domain.BriefSectionKey;
import com.investary.intelligence.domain.ImpactCategory;
import com.investary.intelligence.domain.Relevance;
import com.investary.intelligence.domain.ResearchState;
import com.investary.investor.application.ProfileView;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.assistant.EvidenceStatus;
import com.investary.knowledge.assistant.PromptBuilder.LabeledHit;
import com.investary.knowledge.search.ResearchAvailabilityService.AvailableSource;
import com.investary.knowledge.search.ResearchAvailabilityService.PendingSource;
import com.investary.knowledge.search.SearchHit;
import com.investary.knowledge.search.SearchHit.MatchType;
import com.investary.portfolio.application.PortfolioViews.HoldingView;

/**
 * The brief's Java-written sections: counts, dates, relevance wording, conflicts, follow-ups and limitations all come
 * from the evidence, with or without validated model text.
 */
class BriefComposerTest {

    private static final Instant START = Instant.parse("2026-10-31T01:00:00Z");
    private static final Instant END = Instant.parse("2026-11-01T01:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final ProfileView NO_PROFILE = new ProfileView(false, null, null, null, null, List.of(), null, null, null, null);
    private static final ProfileView PROFILE = new ProfileView(true, null, null, null, null, List.of(), null, null, null, null);

    @Test
    void aGeneralBriefWithoutResearchSaysSoAndNamesNoPortfolio() {
        Composition composition = compose(general(List.of(), List.of(), ResearchState.NO_MATERIAL_RESEARCH), null);

        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY))
                .contains("Kỳ 08:00 31/10/2026 – 08:00 01/11/2026 (Asia/Ho_Chi_Minh): không có nghiên cứu mới đáng kể.");
        assertThat(text(composition, BriefSectionKey.MARKET_OVERVIEW)).contains("Không có nghiên cứu thị trường mới trong kỳ.");
        assertThat(text(composition, BriefSectionKey.PORTFOLIO_UPDATES)).contains("Bản tin chung: không gắn với danh mục nào.");
        assertThat(text(composition, BriefSectionKey.OPPORTUNITIES)).contains("Không có nghiên cứu mới về mã ngoài danh mục trong kỳ.");
        assertThat(text(composition, BriefSectionKey.RISKS_AND_CONFLICTS)).contains("Không phát hiện quan điểm trái chiều");
        assertThat(text(composition, BriefSectionKey.FOLLOW_UPS)).contains("Không có việc cần theo dõi thêm từ kỳ này.");
        assertThat(composition.limitations()).extracting(Limitation::code).containsExactly("NO_PORTFOLIO");
        assertThat(text(composition, BriefSectionKey.SOURCES_AND_LIMITATIONS)).contains("Bản tin chung, không gắn với danh mục nào.");
        assertThat(composition.content().portfolioName()).isNull();
        assertThat(composition.evidenceStatus()).as("no cited claims").isNull();
        assertThat(composition.citedLabels()).isEmpty();
    }

    @Test
    void pendingOnlyResearchIsCountedAndExplainedByState() {
        List<PendingSource> pending = List.of(pending("PENDING"), pending("NOT_TRACKED"), pending("PROCESSING"), pending("FAILED"),
                pending("SKIPPED"), pending("OUTDATED"), pending("QUARANTINED"));

        Composition composition = compose(general(List.of(), pending, ResearchState.PENDING_ONLY), null);

        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY))
                .contains("chưa có nghiên cứu mới được xử lý xong; 7 nguồn đã nhận nhưng đang chờ xử lý hoặc xử lý lỗi.");
        assertThat(text(composition, BriefSectionKey.FOLLOW_UPS)).contains("Kiểm tra 7 nguồn đã nhận trong kỳ nhưng chưa xử lý xong");
        assertThat(message(composition, "PENDING_SOURCES")).isEqualTo("7 nguồn nhập trong kỳ chưa tìm kiếm được (xử lý lỗi: 1, "
                + "chờ xử lý: 1, đang cập nhật chỉ mục: 1, chờ xử lý: 1, đang xử lý: 1, QUARANTINED: 1, không trích xuất được nội dung: 1); "
                + "chúng sẽ có trong bản tin của kỳ mà chúng được xử lý xong.");
        assertThat(composition.content().pendingSources()).isEqualTo(7);
    }

    @Test
    void aPortfolioBriefCombinesSourcesAssessmentsConflictsAndModelText() {
        Entry fptTcbs = entry("TCBS", "FPT báo cáo", Relevance.DIRECT, List.of("FPT"), List.of(), "S1",
                "FPT: Khuyến nghị: MUA với giá mục tiêu cao hơn.", LocalDate.parse("2026-10-30"), "PUBLISHED");
        Entry fptSsi = entry("ssi", "FPT cập nhật", Relevance.DIRECT, List.of("FPT"), List.of(), "S2",
                "FPT: Khuyến nghị: BÁN do định giá cao.", LocalDate.parse("2026-10-29"), "PUBLISHED");
        Entry market = entry("VNDirect", "Thị trường tuần", Relevance.MARKET, List.of(), List.of(), "S3",
                "Thanh khoản thị trường giảm trong tuần.", LocalDate.parse("2026-10-30"), "PUBLISHED");
        Entry other = entry("TCBS", "HPG cập nhật", Relevance.OTHER, List.of(), List.of("HPG"), "S4",
                "HPG: sản lượng thép tăng.", LocalDate.parse("2026-10-31"), "PUBLISHED");
        AssessmentRef assessment = new AssessmentRef(UUID.randomUUID(), Instant.parse("2026-10-31T05:00:00Z"),
                ImpactCategory.POTENTIAL_RISK, true);
        Review review = new Review(item("Tóm tắt từ mô hình [S1]."), item("Thị trường đi ngang [S3]."),
                Map.of("FPT", List.of(item("FPT: tăng trưởng mảng công nghệ [S1]."))), Map.of("HPG", List.of(item("HPG: đáng đọc thêm [S4]."))),
                List.of(item("Rủi ro định giá [S2].")), List.of(item("Đọc thêm báo cáo SSI [S2].")), List.of());
        BriefEvidence evidence = portfolio(IntelligenceTestData.snapshot().holdings(), List.of(fptTcbs, fptSsi, market, other), List.of(),
                Map.of("FPT", assessment), PROFILE);

        Composition composition = compose(evidence, review);

        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY))
                .contains(": 4 nguồn nghiên cứu mới từ ssi, TCBS, VNDirect. 2 nguồn liên quan tới danh mục (FPT).")
                .contains("Tóm tắt từ mô hình [S1].");
        assertThat(text(composition, BriefSectionKey.MARKET_OVERVIEW))
                .contains("VNDirect — «Thị trường tuần» (công bố ngày 30/10/2026). Trích nguồn: “Thanh khoản thị trường giảm trong tuần.” [S3]")
                .contains("Thị trường đi ngang [S3].");
        String portfolio = text(composition, BriefSectionKey.PORTFOLIO_UPDATES);
        assertThat(portfolio).contains("FPT: TCBS — «FPT báo cáo» (công bố ngày 30/10/2026; liên quan trực tiếp)")
                .contains("FPT: tăng trưởng mảng công nghệ [S1].")
                .contains("FPT: đánh giá tác động ngày 31/10/2026 xếp vào nhóm POTENTIAL_RISK (có diễn giải AI).")
                .contains("Không có nghiên cứu mới trong kỳ về: SCS, VNM.");
        BriefItem assessmentItem = items(composition, BriefSectionKey.PORTFOLIO_UPDATES).stream()
                .filter(i -> i.assessmentId() != null).findFirst().orElseThrow();
        assertThat(assessmentItem.kind()).isEqualTo(BriefItemKind.AI_INTERPRETATION);
        assertThat(text(composition, BriefSectionKey.OPPORTUNITIES)).contains("HPG: TCBS — «HPG cập nhật»").contains("HPG: đáng đọc thêm [S4].");
        assertThat(text(composition, BriefSectionKey.RISKS_AND_CONFLICTS))
                .contains("Quan điểm khác nhau về FPT")
                .contains("khuyến nghị «Mua» (30/10/2026) [S1]")
                .contains("khuyến nghị «Bán» (29/10/2026) [S2]")
                .contains("Investary không chọn bên nào.")
                .contains("Rủi ro định giá [S2].");
        assertThat(text(composition, BriefSectionKey.FOLLOW_UPS))
                .contains("Đọc «FPT báo cáo» của TCBS về FPT [S1].")
                .contains("So sánh các quan điểm khác nhau về FPT")
                .contains("Cập nhật giá thủ công cho FPT, SCS, VNM")
                .contains("Đọc thêm báo cáo SSI [S2].");
        assertThat(text(composition, BriefSectionKey.SOURCES_AND_LIMITATIONS))
                .contains("Nguồn trong bản tin: TCBS (2), VNDirect (1), ssi (1). Ngày của nguồn từ 29/10/2026 đến 31/10/2026.");
        assertThat(composition.limitations()).extracting(Limitation::code).containsExactly("PRICES_STALE");
        assertThat(composition.content().portfolioName()).isEqualTo("Danh mục thử");
        assertThat(composition.evidenceStatus()).isEqualTo(EvidenceStatus.SUPPORTED);
        assertThat(composition.citedLabels()).contains("S1", "S2", "S3", "S4");
    }

    @Test
    void sourceDatesAndArrivalAreQualifiedInClaimsAndLimitations() {
        Entry old = withFlags(entry("TCBS", "Báo cáo cũ", Relevance.MENTION, List.of("FPT"), List.of("HPG"), "S1",
                "FPT và HPG được nhắc tới.", LocalDate.parse("2026-06-01"), "PUBLISHED"), true, false);
        Entry undated = entry(null, "  ", Relevance.MARKET, List.of(), List.of(), "S2", "Không rõ ngày.", null, "UNKNOWN");
        Entry emailed = withFlags(entry("SSI", "Bản tin email", Relevance.MARKET, List.of(), List.of(), "S3", "Bản tin [quan trọng].",
                LocalDate.parse("2026-10-31"), "EMAIL_SENT"), false, true);
        BriefEvidence evidence = new BriefEvidence(IntelligenceTestData.PORTFOLIO, IntelligenceTestData.snapshot(),
                IntelligenceTestData.snapshot().holdings(), List.of(old, undated, emailed), List.of(undated), List.of(), Map.of(), NO_PROFILE,
                List.of(), Map.of(), ResearchState.NEW_RESEARCH);

        Composition composition = compose(evidence, null);

        assertThat(text(composition, BriefSectionKey.PORTFOLIO_UPDATES))
                .contains("FPT: TCBS — «Báo cáo cũ» (công bố ngày 01/06/2026; được nhắc tới cùng mã khác; nhận trong kỳ, không phải mới công bố)");
        String market = text(composition, BriefSectionKey.MARKET_OVERVIEW);
        assertThat(market).contains("Nguồn — «(không có tiêu đề)» (không rõ ngày công bố)")
                .contains("SSI — «Bản tin email» (email gửi ngày 31/10/2026). Trích nguồn: “Bản tin (quan trọng).” [S3]");
        assertThat(composition.limitations()).extracting(Limitation::code).containsExactly("OLD_PUBLICATION", "UNDATED_SOURCE",
                "DATE_FROM_EMAIL", "LATE_ARRIVAL", "OMITTED_SOURCES", "NO_PROFILE", "PRICES_STALE");
        assertThat(message(composition, "OLD_PUBLICATION"))
                .isEqualTo("«Báo cáo cũ» nhận trong kỳ nhưng công bố ngày 01/06/2026; đây không phải nghiên cứu mới công bố.");
        assertThat(message(composition, "LATE_ARRIVAL")).contains("được nhập ngày 31/10/2026 (trước kỳ này)");
        assertThat(message(composition, "OMITTED_SOURCES")).startsWith("1 nguồn mới không được đưa vào phần phân tích");
        assertThat(text(composition, BriefSectionKey.SOURCES_AND_LIMITATIONS)).contains("Nguồn trong bản tin: SSI (1), TCBS (1), không rõ (1).");
        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY)).contains("4 nguồn nghiên cứu mới từ SSI, TCBS.");
    }

    @Test
    void longExcerptsAreShortenedAndOpportunitiesAreDeduplicated() {
        String longText = "HPG " + "sản lượng thép tăng mạnh ".repeat(30);
        Entry first = entry("TCBS", "HPG", Relevance.OTHER, List.of(), List.of("HPG"), "S1", longText, LocalDate.parse("2026-10-31"),
                "PUBLISHED");
        BriefEvidence evidence = portfolio(List.of(), List.of(first, first), List.of(), Map.of(), PROFILE);

        Composition composition = compose(evidence, null);

        List<BriefItem> opportunities = items(composition, BriefSectionKey.OPPORTUNITIES);
        assertThat(opportunities).hasSize(1);
        String excerpt = opportunities.getFirst().text().replaceAll(".*“(.*)”.*", "$1");
        assertThat(excerpt).hasSize(280).endsWith("…");
        assertThat(text(composition, BriefSectionKey.PORTFOLIO_UPDATES)).contains("Danh mục chưa có vị thế mở.");
        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY)).contains("0 nguồn liên quan tới danh mục.");
    }

    @Test
    void followUpsAreCappedAndPlainHoldingAssessmentsAreFacts() {
        List<Entry> direct = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            direct.add(entry("TCBS", "FPT " + i, Relevance.DIRECT, List.of("FPT"), List.of(), "S" + i, "FPT tin " + i,
                    LocalDate.parse("2026-10-30"), "PUBLISHED"));
        }
        AssessmentRef plain = new AssessmentRef(UUID.randomUUID(), Instant.parse("2026-10-31T05:00:00Z"), ImpactCategory.MONITORING_ONLY,
                false);
        List<PendingSource> pending = List.of(pending("FAILED"));
        Review review = new Review(null, null, Map.of(), Map.of(), List.of(), List.of(item("A"), item("B"), item("C")), List.of());
        BriefEvidence evidence = portfolio(IntelligenceTestData.snapshot().holdings(), direct, pending, Map.of("SCS", plain), PROFILE);

        Composition composition = compose(evidence, review);

        assertThat(items(composition, BriefSectionKey.FOLLOW_UPS)).hasSize(8);
        BriefItem scs = items(composition, BriefSectionKey.PORTFOLIO_UPDATES).stream().filter(i -> "SCS".equals(i.symbol()))
                .findFirst().orElseThrow();
        assertThat(scs.kind()).isEqualTo(BriefItemKind.PORTFOLIO_FACT);
        assertThat(scs.text()).endsWith("xếp vào nhóm MONITORING_ONLY.");
        assertThat(text(composition, BriefSectionKey.EXECUTIVE_SUMMARY)).contains("1 nguồn khác đã nhận nhưng chưa xử lý xong.");
    }

    // ---- helpers ----

    private static Composition compose(BriefEvidence evidence, Review review) {
        return BriefComposer.compose(evidence, START, END, ZONE, review, List.of());
    }

    private static BriefEvidence general(List<Entry> entries, List<PendingSource> pending, ResearchState state) {
        return new BriefEvidence(null, null, List.of(), entries, List.of(), pending, Map.of(), NO_PROFILE, List.of(), Map.of(), state);
    }

    private static BriefEvidence portfolio(List<HoldingView> holdings, List<Entry> entries, List<PendingSource> pending,
                                           Map<String, AssessmentRef> assessments, ProfileView profile) {
        return new BriefEvidence(IntelligenceTestData.PORTFOLIO, IntelligenceTestData.snapshot(), holdings, entries, List.of(), pending,
                Map.of(), profile, List.of(), assessments, ResearchState.NEW_RESEARCH);
    }

    static Entry entry(String brokerage, String title, Relevance relevance, List<String> held, List<String> others, String label,
                       String text, LocalDate published, String dateBasis) {
        UUID sourceId = UUID.randomUUID();
        List<String> tickers = new ArrayList<>(held);
        tickers.addAll(others);
        AvailableSource source = new AvailableSource(UUID.randomUUID(), KnowledgeSourceType.DOCUMENT, sourceId, title, brokerage, published,
                dateBasis, null, Instant.parse("2026-10-30T20:00:00Z"), Instant.parse("2026-10-31T03:00:00Z"), null, "STOCK_ANALYSIS",
                tickers, "a".repeat(64));
        SearchHit hit = new SearchHit(UUID.randomUUID(), source.knowledgeSourceId(), KnowledgeSourceType.DOCUMENT, sourceId, title,
                brokerage, published, dateBasis, 1, 1, null, 0, text, tickers, null, null, null, null, null, 0,
                EnumSet.noneOf(MatchType.class));
        return new Entry(source, relevance, held, others, List.of(new LabeledHit(label, hit)), List.of(), false, false);
    }

    private static Entry withFlags(Entry entry, boolean oldPublication, boolean lateArrival) {
        return new Entry(entry.source(), entry.relevance(), entry.heldSymbols(), entry.otherTickers(), entry.hits(), entry.receivedVia(),
                oldPublication, lateArrival);
    }

    private static PendingSource pending(String state) {
        return new PendingSource(KnowledgeSourceType.DOCUMENT, UUID.randomUUID(), "Đang chờ", "TCBS", Instant.parse("2026-10-31T02:00:00Z"),
                null, state);
    }

    private static BriefItem item(String text) {
        return new BriefItem(BriefItemKind.AI_INTERPRETATION, text, EvidenceStatus.SUPPORTED, List.of(), null, null, null, null, null, null);
    }

    private static List<BriefItem> items(Composition composition, BriefSectionKey key) {
        return composition.content().sections().stream().filter(s -> s.key() == key).map(BriefSection::items).findFirst().orElseThrow();
    }

    private static String text(Composition composition, BriefSectionKey key) {
        return String.join("\n", items(composition, key).stream().map(BriefItem::text).toList());
    }

    private static String message(Composition composition, String code) {
        return composition.limitations().stream().filter(l -> l.code().equals(code)).map(Limitation::message).findFirst().orElseThrow();
    }
}
