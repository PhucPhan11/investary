package com.investary.automation.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.investary.automation.WorkflowProperties;
import com.investary.automation.application.settings.AutomationSettings;
import com.investary.automation.application.workflow.StageResult.Done;
import com.investary.automation.application.workflow.StageResult.Wait;
import com.investary.automation.domain.StageStatus;
import com.investary.automation.domain.WorkflowSourceType;
import com.investary.automation.domain.WorkflowStage;
import com.investary.automation.domain.WorkflowTrigger;
import com.investary.automation.persistence.AutomationJobQueue.ClaimedJob;
import com.investary.automation.persistence.WorkflowStore;
import com.investary.automation.persistence.WorkflowStore.GmailSource;
import com.investary.automation.persistence.WorkflowStore.StageRow;
import com.investary.automation.persistence.WorkflowStore.WorkflowRow;
import com.investary.research.application.DownloadNotAllowedException;
import com.investary.research.application.DownloadRequestService;
import com.investary.research.application.LinkNotFoundException;
import com.investary.research.application.ResearchQueryService;
import com.investary.research.application.SourceLinkView;
import com.investary.research.link.LinkCategory;
import com.investary.research.link.LinkStatus;

import tools.jackson.databind.json.JsonMapper;

/**
 * Automatic downloads: only for Gmail mail whose rule allows it, within the per-email and per-sync-run budgets; then the
 * stage waits for the download worker and summarises what arrived.
 */
class DownloadStageTest {

    private static final Instant NOW = Instant.parse("2026-11-01T02:00:00Z");
    private static final UUID EMAIL = UUID.randomUUID();
    private static final UUID SYNC_RUN = UUID.randomUUID();

    private final ResearchQueryService research = mock(ResearchQueryService.class);
    private final DownloadRequestService downloads = mock(DownloadRequestService.class);
    private final WorkflowStore store = mock(WorkflowStore.class);
    private final AutomationSettings settings = mock(AutomationSettings.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final DownloadStage stage = new DownloadStage(research, downloads, store, settings, json, Clock.fixed(NOW, ZoneOffset.UTC));
    private final WorkflowRow workflow = new WorkflowRow(UUID.randomUUID(), WorkflowSourceType.EMAIL, EMAIL, StageStatus.RUNNING,
            WorkflowTrigger.GMAIL, "v1", null, 1, NOW, null, NOW);

    @BeforeEach
    void setUp() {
        WorkflowProperties properties = new WorkflowProperties(true, 3, Duration.ofMillis(1), Duration.ofSeconds(10), Duration.ofMinutes(30),
                Duration.ofMinutes(30), 3, 4, true, 10, false, new WorkflowProperties.Worker(false, 1, Duration.ofSeconds(1),
                Duration.ofMinutes(10), Duration.ofMinutes(5)));
        when(settings.workflow()).thenReturn(properties);
        when(settings.autoPdfDownloadEnabled()).thenReturn(true);
        when(store.stage(any(), any())).thenReturn(Optional.empty());
        when(store.gmailSource(EMAIL)).thenReturn(Optional.of(new GmailSource(SYNC_RUN, true, "TCBS")));
    }

    @Test
    void anEmailWithoutResearchLinksIsSkipped() {
        links(link(LinkCategory.OTHER, LinkStatus.READY));

        Done done = (Done) stage.run(job(false, null), workflow);

        assertThat(done.status()).isEqualTo(StageStatus.SKIPPED);
        assertThat(done.reason()).isEqualTo("NO_ELIGIBLE_LINKS");
        assertThat(done.next()).extracting(StageResult.NextJob::type).containsExactly(com.investary.automation.domain.JobType.INDEX);
    }

    @Test
    void gmailMailWaitsForItsRuleMappingUntilTheDeadline() {
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY));
        when(store.gmailSource(EMAIL)).thenReturn(Optional.empty());

        assertThat(stage.run(job(false, null), workflow)).isEqualTo(new Wait(Duration.ofSeconds(10), Duration.ofMinutes(5)));
        assertThat(stage.run(job(false, NOW.plusSeconds(60)), workflow)).isInstanceOf(Wait.class);

        Done expired = (Done) stage.run(job(false, NOW.minusSeconds(1)), workflow);
        assertThat(expired.reason()).as("no mapping means no rule allowed it").isEqualTo("AUTO_DOWNLOAD_DISABLED");
    }

    @Test
    void uploadsRulesWithoutTheOptionAndTheGlobalSwitchNeverDownload() {
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY), link(LinkCategory.MARKET_REPORT, LinkStatus.DOWNLOADED));
        WorkflowRow upload = new WorkflowRow(workflow.id(), WorkflowSourceType.EMAIL, EMAIL, StageStatus.RUNNING, WorkflowTrigger.EMAIL_IMPORT,
                "v1", null, 0, NOW, null, NOW);
        when(store.gmailSource(EMAIL)).thenReturn(Optional.empty());
        Done fromUpload = (Done) stage.run(job(false, null), upload);
        assertThat(fromUpload.reason()).isEqualTo("AUTO_DOWNLOAD_DISABLED");
        assertThat(fromUpload.counts()).containsEntry("researchLinks", 2).containsEntry("awaitingManualDownload", 1)
                .containsEntry("downloaded", 1L);

        when(store.gmailSource(EMAIL)).thenReturn(Optional.of(new GmailSource(SYNC_RUN, false, "TCBS")));
        assertThat(((Done) stage.run(job(false, null), workflow)).reason()).isEqualTo("AUTO_DOWNLOAD_DISABLED");

        when(store.gmailSource(EMAIL)).thenReturn(Optional.of(new GmailSource(SYNC_RUN, true, "TCBS")));
        when(settings.autoPdfDownloadEnabled()).thenReturn(false);
        assertThat(((Done) stage.run(job(false, null), workflow)).reason()).isEqualTo("AUTO_DOWNLOAD_DISABLED");
        verify(downloads, never()).request(any(), any());
    }

    @Test
    void requestsWithinBothBudgetsAndCountsBlockedAndOverLimitLinks() {
        // 3 per email minus 1 already requested = 2; the sync run allows 4 - 1 = 3: the email budget wins.
        SourceLinkView allowed = link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY);
        SourceLinkView blocked = link(LinkCategory.STOCK_RESEARCH, LinkStatus.READY);
        SourceLinkView extra = link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY);
        links(allowed, blocked, extra);
        when(store.autoDownloadsForSyncRun(SYNC_RUN)).thenReturn(1);
        when(downloads.request(EMAIL, blocked.id())).thenThrow(new DownloadNotAllowedException("not allowlisted"));

        StageResult result = stage.run(job(false, null), workflow);

        assertThat(result).isEqualTo(new Wait(Duration.ofSeconds(10), Duration.ofMinutes(30), true));
        verify(downloads).request(EMAIL, allowed.id());
        verify(downloads, never()).request(EMAIL, extra.id());
        verify(store).linkSyncRun(workflow.id(), SYNC_RUN);
        verify(store).addAutoDownloads(workflow.id(), 1);
        ArgumentCaptor<String> counts = ArgumentCaptor.forClass(String.class);
        verify(store).updateStage(eq(workflow.id()), eq(WorkflowStage.DOCUMENTS_PROCESSED), eq(StageStatus.RUNNING), any(), counts.capture());
        assertThat(json.readTree(counts.getValue()).toString()).isEqualTo("{\"researchLinks\":3,\"requested\":1,\"blocked\":1,\"overLimit\":1}");
    }

    @Test
    void aDeletedLinkOrAnExhaustedSyncRunBudgetRequestsNothing() {
        SourceLinkView gone = link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY);
        links(gone);
        when(downloads.request(EMAIL, gone.id())).thenThrow(new LinkNotFoundException(gone.id()));
        stage.run(job(false, null), workflow);
        verify(store, never()).addAutoDownloads(any(), org.mockito.ArgumentMatchers.anyInt());

        when(store.autoDownloadsForSyncRun(SYNC_RUN)).thenReturn(10);
        stage.run(job(false, null), workflow);
        verify(downloads, org.mockito.Mockito.times(1)).request(any(), any());
    }

    @Test
    void aResumedJobWaitsWhileDownloadsRunAndGivesUpAtTheDeadline() {
        requested("{\"researchLinks\":2,\"requested\":2,\"blocked\":0,\"overLimit\":0}");
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADING), link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADED));

        assertThat(stage.run(job(true, NOW.plusSeconds(60)), workflow)).isEqualTo(new Wait(Duration.ofSeconds(10), Duration.ofMinutes(30)));
        Done timedOut = (Done) stage.run(job(true, NOW.minusSeconds(1)), workflow);
        assertThat(timedOut.status()).isEqualTo(StageStatus.PARTIAL);
        assertThat(timedOut.reason()).isEqualTo("DOWNLOAD_TIMEOUT");
        assertThat(timedOut.counts()).containsEntry("stillDownloading", 1L).containsEntry("downloaded", 1L).containsEntry("requested", 2L);
    }

    @Test
    void aResumedJobSummarisesTheOutcome() {
        requested("{\"researchLinks\":2,\"requested\":2,\"blocked\":0,\"overLimit\":0}");
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADED), link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADED));
        assertThat(outcome()).isEqualTo("COMPLETED/null");

        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY));
        assertThat(outcome()).isEqualTo("SKIPPED/NO_ELIGIBLE_LINKS");

        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.FAILED));
        assertThat(outcome()).isEqualTo("FAILED/DOWNLOADS_FAILED");

        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.FAILED), link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADED));
        assertThat(outcome()).isEqualTo("PARTIAL/SOME_DOWNLOADS_FAILED");

        requested("{\"researchLinks\":2,\"requested\":1,\"blocked\":0,\"overLimit\":1,\"note\":\"x\"}");
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.DOWNLOADED), link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY));
        assertThat(outcome()).isEqualTo("PARTIAL/DOWNLOAD_LIMIT_REACHED");

        requested("{\"researchLinks\":1,\"requested\":0,\"blocked\":1,\"overLimit\":0}");
        links(link(LinkCategory.RESEARCH_REPORT, LinkStatus.READY));
        assertThat(outcome()).isEqualTo("FAILED/DOWNLOADS_FAILED");
    }

    private String outcome() {
        Done done = (Done) stage.run(job(true, null), workflow);
        return done.status() + "/" + done.reason();
    }

    private void requested(String counts) {
        when(store.stage(workflow.id(), WorkflowStage.DOCUMENTS_PROCESSED)).thenReturn(Optional.of(new StageRow(
                WorkflowStage.DOCUMENTS_PROCESSED, StageStatus.RUNNING, null, counts, NOW, null, NOW)));
    }

    private void links(SourceLinkView... links) {
        when(research.links(EMAIL)).thenReturn(new ArrayList<>(List.of(links)));
    }

    private static SourceLinkView link(LinkCategory category, LinkStatus status) {
        return new SourceLinkView(UUID.randomUUID(), 0, "Báo cáo", "https://research.example.com/a.pdf", "https://research.example.com/a.pdf",
                "research.example.com", null, "vi", category, "RULE", null, status, NOW, null, null, null, null);
    }

    private static ClaimedJob job(boolean resumed, Instant deadline) {
        return new ClaimedJob(UUID.randomUUID(), com.investary.automation.domain.JobType.DOWNLOADS, UUID.randomUUID(), null, 1, 3, deadline,
                resumed, UUID.randomUUID());
    }
}
