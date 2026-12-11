package com.investary.automation.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.investary.automation.WorkflowProperties;
import com.investary.automation.application.settings.AutomationSettings;
import com.investary.automation.application.workflow.StageResult.Done;
import com.investary.automation.domain.JobType;
import com.investary.automation.domain.StageStatus;
import com.investary.automation.domain.WorkflowSourceType;
import com.investary.automation.domain.WorkflowStage;
import com.investary.automation.domain.WorkflowTrigger;
import com.investary.automation.persistence.AutomationJobQueue.ClaimedJob;
import com.investary.automation.persistence.WorkflowStore;
import com.investary.automation.persistence.WorkflowStore.MatchRow;
import com.investary.automation.persistence.WorkflowStore.WorkflowRow;
import com.investary.document.domain.Document;
import com.investary.email.application.EmailViews.EmailDetail;
import com.investary.intelligence.application.SourceRelevanceService;
import com.investary.intelligence.application.SourceRelevanceService.PortfolioRelevance;
import com.investary.intelligence.application.SourceRelevanceService.RelevantHolding;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.search.ChunkLookupService;
import com.investary.research.application.LinkedDocumentView;
import com.investary.research.application.ResearchItemView;
import com.investary.research.application.ResearchQueryService;
import com.investary.research.application.SourceLinkView;
import com.investary.research.extraction.ResearchItemType;
import com.investary.research.link.LinkCategory;

/**
 * Deterministic matching: tickers only from stored data (chunks, document metadata, research items, research link hints), market
 * context only for market-wide items when enabled, and assessments queued per relevant portfolio.
 */
class MatchStageTest {

    private static final Instant NOW = Instant.parse("2026-11-01T02:00:00Z");
    private static final UUID EMAIL = UUID.randomUUID();
    private static final UUID REPORT = UUID.randomUUID();

    private final WorkflowSources sources = mock(WorkflowSources.class);
    private final ResearchQueryService research = mock(ResearchQueryService.class);
    private final ChunkLookupService chunks = mock(ChunkLookupService.class);
    private final SourceRelevanceService relevance = mock(SourceRelevanceService.class);
    private final WorkflowStore store = mock(WorkflowStore.class);
    private final AutomationSettings settings = mock(AutomationSettings.class);
    private final MatchStage stage = new MatchStage(sources, research, chunks, relevance, store, settings, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        settings(true, true);
        when(chunks.sourceTickers(any(), any())).thenReturn(Set.of());
        when(sources.fingerprint(any())).thenReturn("f".repeat(64));
    }

    @Test
    void anEmailCollectsTickersFromEveryStoredSourceAndQueuesAnAssessmentPerPortfolio() {
        EmailDetail email = mock(EmailDetail.class);
        when(email.sentAt()).thenReturn(Instant.parse("2026-10-31T20:00:00Z"));
        when(sources.email(EMAIL)).thenReturn(email);
        when(chunks.sourceTickers(KnowledgeSourceType.EMAIL, EMAIL)).thenReturn(Set.of("FPT"));
        LinkedDocumentView report = mock(LinkedDocumentView.class);
        when(report.documentId()).thenReturn(REPORT);
        when(report.ticker()).thenReturn(" hpg ");
        when(sources.linkedDocuments(EMAIL)).thenReturn(List.of(report));
        when(chunks.sourceTickers(KnowledgeSourceType.DOCUMENT, REPORT)).thenReturn(Set.of("VNM"));
        when(research.researchItems(EMAIL)).thenReturn(List.of(item(ResearchItemType.STOCK_RECOMMENDATION, "scs"),
                item(ResearchItemType.MARKET_UPDATE, null)));
        when(research.links(EMAIL)).thenReturn(List.of(link(LinkCategory.STOCK_RESEARCH, "MWG"), link(LinkCategory.OTHER, "XXX"),
                link(LinkCategory.RESEARCH_REPORT, " ")));
        UUID portfolio = UUID.randomUUID();
        UUID instrument = UUID.randomUUID();
        when(relevance.match(any(), anyBoolean())).thenReturn(List.of(new PortfolioRelevance(portfolio, "s".repeat(64),
                List.of(new RelevantHolding(instrument, "FPT", "STOCK")), true)));

        Done done = (Done) stage.run(job(), workflow(WorkflowSourceType.EMAIL, EMAIL));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> tickers = ArgumentCaptor.forClass(Collection.class);
        verify(relevance).match(tickers.capture(), eq(true));
        assertThat(tickers.getValue()).containsExactly("FPT", "HPG", "MWG", "SCS", "VNM");
        ArgumentCaptor<List<MatchRow>> rows = rowsCaptor();
        verify(store).replaceMatches(any(), rows.capture(), eq(NOW));
        assertThat(rows.getValue()).singleElement().satisfies(row -> {
            assertThat(row.matchKind()).isEqualTo("DIRECT");
            assertThat(row.publishedOn()).as("sent date in the market zone").isEqualTo(LocalDate.parse("2026-11-01"));
        });
        assertThat(done.counts()).containsEntry("tickers", 5).containsEntry("portfolios", 1).containsEntry("holdings", 1);
        assertThat(done.next()).singleElement().satisfies(next -> {
            assertThat(next.type()).isEqualTo(JobType.ASSESS);
            assertThat(next.portfolioId()).isEqualTo(portfolio);
            assertThat(next.keyPart()).isEqualTo("s".repeat(16) + ":" + "f".repeat(16));
        });
        assertThat(done.otherStages()).isEmpty();
    }

    @Test
    void aDocumentWithoutRelevantHoldingsSkipsTheAssessment() {
        Document document = mock(Document.class);
        when(document.getTicker()).thenReturn("FPT");
        when(document.getPublishedOn()).thenReturn(LocalDate.parse("2026-10-30"));
        when(sources.document(REPORT)).thenReturn(document);
        when(relevance.match(any(), anyBoolean())).thenReturn(List.of());

        Done done = (Done) stage.run(job(), workflow(WorkflowSourceType.DOCUMENT, REPORT));

        verify(relevance).match(Set.of("FPT"), false);
        assertThat(done.reason()).isEqualTo("NO_RELEVANT_HOLDINGS");
        assertThat(done.otherStages()).singleElement().satisfies(update -> {
            assertThat(update.stage()).isEqualTo(WorkflowStage.IMPACT_ASSESSED);
            assertThat(update.status()).isEqualTo(StageStatus.SKIPPED);
            assertThat(update.reason()).isEqualTo("NO_RELEVANT_HOLDINGS");
        });
    }

    @Test
    void marketContextOnlyPortfoliosAreRecordedAndAutoAssessCanBeOff() {
        settings(false, true);
        EmailDetail email = mock(EmailDetail.class);
        when(email.importedAt()).thenReturn(Instant.parse("2026-10-30T01:00:00Z"));
        when(sources.email(EMAIL)).thenReturn(email);
        when(research.researchItems(EMAIL)).thenReturn(List.of(item(ResearchItemType.MACRO_UPDATE, null)));
        when(research.links(EMAIL)).thenReturn(List.of());
        when(sources.linkedDocuments(EMAIL)).thenReturn(List.of());
        when(relevance.match(any(), anyBoolean())).thenReturn(List.of(new PortfolioRelevance(UUID.randomUUID(), "abc", List.of(), true)));

        Done done = (Done) stage.run(job(), workflow(WorkflowSourceType.EMAIL, EMAIL));

        ArgumentCaptor<List<MatchRow>> rows = rowsCaptor();
        verify(store).replaceMatches(any(), rows.capture(), eq(NOW));
        assertThat(rows.getValue()).singleElement().satisfies(row -> {
            assertThat(row.matchKind()).isEqualTo("MARKET_CONTEXT");
            assertThat(row.instrumentId()).isNull();
            assertThat(row.publishedOn()).as("import date when the sent date is unknown").isEqualTo(LocalDate.parse("2026-10-30"));
        });
        assertThat(done.next()).isEmpty();
        assertThat(done.otherStages()).singleElement().satisfies(u -> assertThat(u.reason()).isEqualTo("AUTO_ASSESS_DISABLED"));
    }

    @Test
    void marketWideItemsDoNotAskForMarketContextWhenTheSettingIsOff() {
        settings(true, false);
        EmailDetail email = mock(EmailDetail.class);
        when(email.sentAt()).thenReturn(NOW);
        when(sources.email(EMAIL)).thenReturn(email);
        when(research.researchItems(EMAIL)).thenReturn(List.of(item(ResearchItemType.MARKET_UPDATE, null)));
        when(research.links(EMAIL)).thenReturn(List.of());
        when(sources.linkedDocuments(EMAIL)).thenReturn(List.of());
        when(relevance.match(any(), anyBoolean())).thenReturn(List.of());

        stage.run(job(), workflow(WorkflowSourceType.EMAIL, EMAIL));

        verify(relevance).match(any(), eq(false));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<MatchRow>> rowsCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    private void settings(boolean autoAssess, boolean marketContext) {
        when(settings.workflow()).thenReturn(new WorkflowProperties(true, 3, Duration.ofMillis(1), Duration.ofSeconds(10),
                Duration.ofMinutes(30), Duration.ofMinutes(20), 3, 4, autoAssess, 10, marketContext,
                new WorkflowProperties.Worker(false, 1, Duration.ofSeconds(1), Duration.ofMinutes(10), Duration.ofMinutes(5))));
    }

    private static ResearchItemView item(ResearchItemType type, String ticker) {
        return new ResearchItemView(UUID.randomUUID(), type, ticker, "TCBS", NOW, "Mục", "Nội dung", null, "RULE", "1", "vi");
    }

    private static SourceLinkView link(LinkCategory category, String tickerHint) {
        return new SourceLinkView(UUID.randomUUID(), 0, "Báo cáo", "https://r.example.com/a.pdf", "https://r.example.com/a.pdf", "r.example.com",
                null, "vi", category, "RULE", tickerHint, com.investary.research.link.LinkStatus.READY, NOW, null, null, null, null);
    }

    private static WorkflowRow workflow(WorkflowSourceType type, UUID source) {
        return new WorkflowRow(UUID.randomUUID(), type, source, StageStatus.RUNNING, WorkflowTrigger.GMAIL, "v1", null, 0, NOW, null, NOW);
    }

    private static ClaimedJob job() {
        return new ClaimedJob(UUID.randomUUID(), JobType.MATCH, UUID.randomUUID(), null, 1, 3, null, false, UUID.randomUUID());
    }
}
