package com.investary.intelligence.application;

import static com.investary.intelligence.IntelligenceTestData.FPT;
import static com.investary.intelligence.IntelligenceTestData.PORTFOLIO;
import static com.investary.intelligence.IntelligenceTestData.VNM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.intelligence.IntelligenceTestData;
import com.investary.intelligence.application.BriefEvidenceCollector.BriefEvidence;
import com.investary.intelligence.application.BriefEvidenceCollector.Entry;
import com.investary.intelligence.domain.ImpactAssessment;
import com.investary.intelligence.domain.ImpactAssessmentItem;
import com.investary.intelligence.domain.ImpactCategory;
import com.investary.intelligence.domain.Relevance;
import com.investary.intelligence.domain.ResearchState;
import com.investary.intelligence.persistence.ImpactAssessmentItemRepository;
import com.investary.intelligence.persistence.ImpactAssessmentRepository;
import com.investary.investor.application.InvestorQueryService;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.search.ChunkLookupService;
import com.investary.knowledge.search.ResearchAvailabilityService;
import com.investary.knowledge.search.ResearchAvailabilityService.AvailableSource;
import com.investary.knowledge.search.ResearchAvailabilityService.PendingSource;
import com.investary.knowledge.search.SearchHit;
import com.investary.portfolio.application.PortfolioQueryService;
import com.investary.portfolio.application.PortfolioViews.InstrumentView;
import com.investary.portfolio.application.PortfolioViews.PortfolioSnapshot;

class BriefEvidenceCollectorTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Instant START = Instant.parse("2026-10-30T01:00:00Z");
    private static final Instant END = Instant.parse("2026-10-31T01:00:00Z");
    private static final LocalDate DAY = LocalDate.parse("2026-10-30");

    private final ResearchAvailabilityService availability = mock(ResearchAvailabilityService.class);
    private final ChunkLookupService chunkLookup = mock(ChunkLookupService.class);
    private final PortfolioQueryService portfolios = mock(PortfolioQueryService.class);
    private final InvestorQueryService investor = mock(InvestorQueryService.class);
    private final ImpactAssessmentRepository assessments = mock(ImpactAssessmentRepository.class);
    private final ImpactAssessmentItemRepository items = mock(ImpactAssessmentItemRepository.class);
    private final List<AvailableSource> available = new ArrayList<>();
    private final Map<UUID, List<SearchHit>> chunks = new HashMap<>();

    private BriefEvidenceCollector collector(int maxSources) {
        BriefProperties properties = new BriefProperties(true, new BriefProperties.Schedule("0 0 8 * * *", "Asia/Ho_Chi_Minh"),
                Duration.ofHours(12), BriefProperties.NoResearchMode.SKIP, maxSources, 2, 1000, 7, 5, 3, Duration.ofMillis(1),
                Duration.ofSeconds(30), new BriefProperties.Worker(false, 1, Duration.ofSeconds(1), Duration.ofMinutes(15)));
        return new BriefEvidenceCollector(availability, chunkLookup, portfolios, investor, assessments, items, BriefSettings.fixed(properties));
    }

    @BeforeEach
    void setUp() {
        PortfolioSnapshot base = IntelligenceTestData.snapshot();
        List<InstrumentView> instruments = List.of(IntelligenceTestData.instrument(FPT, "FPT", "FPT", "FPT Corp", " "),
                IntelligenceTestData.instrument(VNM, "VNM", "Vinamilk", "VINAMILK"));
        when(portfolios.snapshot(PORTFOLIO)).thenReturn(new PortfolioSnapshot(base.portfolio(), base.summary(), base.holdings(), instruments));
        when(availability.available(any(), any(), any())).thenReturn(available);
        when(availability.pending(any(), any())).thenReturn(List.of());
        when(availability.documentsOfEmails(anyCollection())).thenReturn(Map.of());
        when(availability.chunks(any(), any(), anyInt())).thenAnswer(call -> chunks.getOrDefault(call.getArgument(0), List.of()));
        when(chunkLookup.currentHashes(anyCollection())).thenReturn(Map.of());
    }

    @Test
    void aGeneralBriefWithNothingNewReportsPendingOrNothing() {
        BriefEvidence nothing = collector(12).collect(null, START, END, ZONE, END);
        assertThat(nothing.state()).isEqualTo(ResearchState.NO_MATERIAL_RESEARCH);
        assertThat(nothing.holdings()).isEmpty();
        assertThat(nothing.assessments()).isEmpty();

        when(availability.pending(START, END)).thenReturn(List.of(new PendingSource(KnowledgeSourceType.EMAIL, UUID.randomUUID(), "Bản tin",
                "SSI", START.plusSeconds(60), START, "PENDING")));
        assertThat(collector(12).collect(null, START, END, ZONE, END).state()).isEqualTo(ResearchState.PENDING_ONLY);
        verify(portfolios, never()).snapshot(any());
        verify(assessments, never()).findByPortfolioIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanEqualOrderByCreatedAtDesc(any(), any(),
                any());
    }

    @Test
    void anEmailIsFoldedIntoItsNewDocument() {
        AvailableSource pdf = source(KnowledgeSourceType.DOCUMENT, "FPT - cập nhật", "FPT", List.of(), DAY);
        AvailableSource email = source(KnowledgeSourceType.EMAIL, "Báo cáo mới", null, List.of("FPT"), DAY);
        AvailableSource otherEmail = source(KnowledgeSourceType.EMAIL, "Bản tin thị trường", null, List.of(), DAY);
        available.addAll(List.of(pdf, email, otherEmail));
        when(availability.documentsOfEmails(List.of(email.sourceId(), otherEmail.sourceId())))
                .thenReturn(Map.of(email.sourceId(), List.of(pdf.sourceId()), otherEmail.sourceId(), List.of(UUID.randomUUID())));
        chunk(pdf, "Lợi nhuận FPT tăng 20%.");
        chunk(otherEmail, "Thanh khoản giảm.");

        BriefEvidence evidence = collector(12).collect(PORTFOLIO, START, END, ZONE, END);

        assertThat(evidence.entries()).extracting(e -> e.source().sourceId()).containsExactly(pdf.sourceId(), otherEmail.sourceId());
        assertThat(evidence.entries().getFirst().receivedVia()).containsExactly(email.sourceId());
        assertThat(evidence.newSources()).isEqualTo(2);
        assertThat(evidence.state()).isEqualTo(ResearchState.NEW_RESEARCH);
    }

    @Test
    void sourcesAreRankedByRelevanceThenNewestPublication() {
        AvailableSource other = source(KnowledgeSourceType.DOCUMENT, "HPG cập nhật", "HPG", List.of(), DAY);
        AvailableSource market = source(KnowledgeSourceType.EMAIL, "Thị trường", null, List.of(), DAY);
        AvailableSource mention = source(KnowledgeSourceType.EMAIL, "Bản tin sáng", null, List.of("fpt", "HPG"), DAY);
        AvailableSource titled = source(KnowledgeSourceType.EMAIL, "Vinamilk: VNM tăng giá", null, List.of("VNM", "HPG"), DAY.minusDays(1));
        AvailableSource byAlias = source(KnowledgeSourceType.EMAIL, "Tin doanh nghiệp", null, List.of("FPT CORP"), null);
        AvailableSource own = source(KnowledgeSourceType.DOCUMENT, "Báo cáo", " vnm ", List.of("HPG", "MWG"), DAY);
        available.addAll(List.of(other, market, mention, titled, byAlias, own));
        available.forEach(source -> chunk(source, "Nội dung " + source.title()));

        BriefEvidence evidence = collector(12).collect(PORTFOLIO, START, END, ZONE, END);

        assertThat(evidence.entries()).extracting(Entry::relevance).containsExactly(Relevance.DIRECT, Relevance.DIRECT, Relevance.DIRECT,
                Relevance.MENTION, Relevance.MARKET, Relevance.OTHER);
        assertThat(evidence.entries()).extracting(e -> e.source().title()).containsExactly("Báo cáo", "Vinamilk: VNM tăng giá",
                "Tin doanh nghiệp", "Bản tin sáng", "Thị trường", "HPG cập nhật");
        Entry ownEntry = evidence.entries().getFirst();
        assertThat(ownEntry.heldSymbols()).containsExactly("VNM");
        assertThat(ownEntry.otherTickers()).containsExactly("HPG", "MWG");
        assertThat(evidence.entries().get(2).heldSymbols()).containsExactly("FPT");
        assertThat(evidence.labeled()).extracting(h -> h.label()).containsExactly("S1", "S2", "S3", "S4", "S5", "S6");
        verify(availability).chunks(eq(other.knowledgeSourceId()), eq(List.of("HPG")), eq(2));
        verify(availability).chunks(eq(own.knowledgeSourceId()), eq(List.of("VNM")), eq(2));
    }

    @Test
    void oldPublicationsAndLateArrivalsAreFlagged() {
        AvailableSource old = new AvailableSource(UUID.randomUUID(), KnowledgeSourceType.DOCUMENT, UUID.randomUUID(), "FPT 2025", "SSI",
                DAY.minusDays(30), "PUBLISHED", null, START.minusSeconds(3600), START.plusSeconds(60), "FPT", null, List.of(), "h");
        available.add(old);
        chunk(old, "Báo cáo cũ.");

        Entry entry = collector(12).collect(PORTFOLIO, START, END, ZONE, END).entries().getFirst();

        assertThat(entry.oldPublication()).isTrue();
        assertThat(entry.lateArrival()).isTrue();
    }

    @Test
    void limitsOmitSourcesAndDropRepeatedOrOversizedChunks() {
        AvailableSource first = source(KnowledgeSourceType.DOCUMENT, "FPT", "FPT", List.of(), DAY);
        AvailableSource repeat = source(KnowledgeSourceType.DOCUMENT, "VNM", "VNM", List.of(), DAY.minusDays(1));
        AvailableSource oversized = source(KnowledgeSourceType.DOCUMENT, "VNM 2", "VNM", List.of(), DAY.minusDays(2));
        AvailableSource second = source(KnowledgeSourceType.DOCUMENT, "VNM 3", "VNM", List.of(), DAY.minusDays(3));
        AvailableSource beyond = source(KnowledgeSourceType.DOCUMENT, "VNM 4", "VNM", List.of(), DAY.minusDays(4));
        available.addAll(List.of(beyond, second, oversized, repeat, first));
        chunk(first, "Doanh thu tăng.", " Doanh thu tăng. ");
        chunk(repeat, "Doanh thu tăng.");
        chunk(oversized, "x".repeat(2000));
        chunk(second, "Biên lợi nhuận cải thiện.");
        chunk(beyond, "Không được dùng.");

        BriefEvidence evidence = collector(2).collect(PORTFOLIO, START, END, ZONE, END);

        assertThat(evidence.entries()).extracting(e -> e.source().title()).containsExactly("FPT", "VNM 3");
        assertThat(evidence.entries()).extracting(Entry::labels).containsExactly(List.of("S1"), List.of("S2"));
        assertThat(evidence.omitted()).extracting(e -> e.source().title()).containsExactly("VNM", "VNM 2", "VNM 4");
        assertThat(evidence.omitted()).allSatisfy(e -> assertThat(e.hits()).isEmpty());
        verify(availability, never()).chunks(eq(beyond.knowledgeSourceId()), any(), anyInt());
    }

    @Test
    void theFirstChunkIsKeptEvenWhenItIsLargerThanTheBudget() {
        AvailableSource big = source(KnowledgeSourceType.DOCUMENT, "FPT", "FPT", List.of(), DAY);
        available.add(big);
        chunk(big, "y".repeat(1500));

        assertThat(collector(12).collect(PORTFOLIO, START, END, ZONE, END).labeled()).hasSize(1);
    }

    @Test
    void theNewestAssessmentItemPerSymbolIsUsed() {
        ImpactAssessment newer = assessment(END.minusSeconds(60));
        ImpactAssessment older = assessment(START.plusSeconds(60));
        when(assessments.findByPortfolioIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanEqualOrderByCreatedAtDesc(PORTFOLIO, START, END))
                .thenReturn(List.of(newer, older));
        List<ImpactAssessmentItem> newerItems = List.of(item("FPT", ImpactCategory.POTENTIAL_RISK, true));
        List<ImpactAssessmentItem> olderItems = List.of(item("FPT", ImpactCategory.DIRECT_HOLDING, false),
                item("VNM", ImpactCategory.MONITORING_ONLY, false));
        UUID newerId = newer.getId();
        UUID olderId = older.getId();
        when(items.findByAssessmentIdOrderByPositionAsc(newerId)).thenReturn(newerItems);
        when(items.findByAssessmentIdOrderByPositionAsc(olderId)).thenReturn(olderItems);

        Map<String, BriefEvidenceCollector.AssessmentRef> refs = collector(12).collect(PORTFOLIO, START, END, ZONE, END).assessments();

        assertThat(refs).containsOnlyKeys("FPT", "VNM");
        assertThat(refs.get("FPT").assessmentId()).isEqualTo(newerId);
        assertThat(refs.get("FPT").aiInterpretation()).isTrue();
        assertThat(refs.get("VNM").category()).isEqualTo(ImpactCategory.MONITORING_ONLY);
    }

    @Test
    void relevanceWithoutHeldSymbolsIsMarketOrOther() {
        AvailableSource source = source(KnowledgeSourceType.EMAIL, null, null, List.of(), DAY);
        assertThat(BriefEvidenceCollector.relevance(source, Set.of(), List.of(), Map.of())).isEqualTo(Relevance.MARKET);
        assertThat(BriefEvidenceCollector.relevance(source, Set.of("HPG"), List.of(), Map.of())).isEqualTo(Relevance.OTHER);
        assertThat(BriefEvidenceCollector.relevance(source, Set.of("FPT", "HPG"), List.of("FPT"), Map.of("FPT", "FPT")))
                .isEqualTo(Relevance.MENTION);
    }

    private void chunk(AvailableSource source, String... contents) {
        List<SearchHit> hits = new ArrayList<>();
        for (String content : contents) {
            hits.add(IntelligenceTestData.hit(source.title(), content, source.tickers(), source.sourceTicker(), source.publishedOn(), "PUBLISHED"));
        }
        chunks.put(source.knowledgeSourceId(), hits);
    }

    private static AvailableSource source(KnowledgeSourceType type, String title, String sourceTicker, List<String> tickers,
                                          LocalDate published) {
        return new AvailableSource(UUID.randomUUID(), type, UUID.randomUUID(), title, "SSI", published, "PUBLISHED", null,
                START.plusSeconds(60), START.plusSeconds(120), sourceTicker, null, tickers, "h");
    }

    private static ImpactAssessment assessment(Instant createdAt) {
        ImpactAssessment assessment = mock(ImpactAssessment.class);
        UUID id = UUID.randomUUID();
        when(assessment.getId()).thenReturn(id);
        when(assessment.getCreatedAt()).thenReturn(createdAt);
        return assessment;
    }

    private static ImpactAssessmentItem item(String symbol, ImpactCategory category, boolean ai) {
        ImpactAssessmentItem item = mock(ImpactAssessmentItem.class);
        when(item.getSymbol()).thenReturn(symbol);
        when(item.getCategory()).thenReturn(category);
        when(item.isAiInterpretation()).thenReturn(ai);
        return item;
    }
}
