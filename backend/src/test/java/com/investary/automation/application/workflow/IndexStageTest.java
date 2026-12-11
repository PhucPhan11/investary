package com.investary.automation.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.automation.WorkflowProperties;
import com.investary.automation.application.workflow.StageResult.Done;
import com.investary.automation.application.workflow.StageResult.Failed;
import com.investary.automation.application.workflow.StageResult.Wait;
import com.investary.automation.domain.JobType;
import com.investary.automation.domain.StageStatus;
import com.investary.automation.domain.WorkflowSourceType;
import com.investary.automation.domain.WorkflowTrigger;
import com.investary.automation.persistence.AutomationJobQueue.ClaimedJob;
import com.investary.automation.persistence.WorkflowStore.WorkflowRow;
import com.investary.knowledge.KnowledgeSourceType;
import com.investary.knowledge.embedding.EmbeddingService;
import com.investary.knowledge.index.KnowledgeIndexService;
import com.investary.knowledge.index.KnowledgeJob;
import com.investary.knowledge.index.KnowledgeJobNotFoundException;
import com.investary.knowledge.index.KnowledgeSourceStatus;
import com.investary.research.application.LinkedDocumentView;

/** The index stage asks the knowledge module to index the email and its reports, then waits for and summarises the result. */
class IndexStageTest {

    private static final Instant NOW = Instant.parse("2026-11-01T02:00:00Z");
    private static final UUID EMAIL = UUID.randomUUID();
    private static final UUID REPORT = UUID.randomUUID();

    private final KnowledgeIndexService index = mock(KnowledgeIndexService.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final WorkflowSources sources = mock(WorkflowSources.class);
    private IndexStage stage;

    @BeforeEach
    void setUp() {
        WorkflowProperties properties = new WorkflowProperties(true, 3, Duration.ofMillis(1), Duration.ofSeconds(10), Duration.ofMinutes(30),
                Duration.ofMinutes(20), 3, 4, true, 10, false, new WorkflowProperties.Worker(false, 1, Duration.ofSeconds(1),
                Duration.ofMinutes(10), Duration.ofMinutes(5)));
        stage = new IndexStage(index, embeddings, sources, properties, Clock.fixed(NOW, ZoneOffset.UTC));
        when(embeddings.isAvailable()).thenReturn(true);
        LinkedDocumentView report = mock(LinkedDocumentView.class);
        when(report.documentId()).thenReturn(REPORT);
        when(sources.linkedDocuments(EMAIL)).thenReturn(List.of(report));
    }

    @Test
    void withoutEmbeddingsIndexingIsSkippedAndMatchingStillRuns() {
        when(embeddings.isAvailable()).thenReturn(false);

        Done done = (Done) stage.run(job(false, null), email());

        assertThat(done.status()).isEqualTo(StageStatus.SKIPPED);
        assertThat(done.reason()).isEqualTo("EMBEDDINGS_NOT_CONFIGURED");
        assertThat(done.next()).extracting(StageResult.NextJob::type).containsExactly(JobType.MATCH);
    }

    @Test
    void outdatedOrFailedEntriesAreRequestedAgainButCurrentOrActiveOnesAreNot() {
        KnowledgeJob stale = state(KnowledgeSourceType.EMAIL, EMAIL, KnowledgeSourceStatus.INDEXED, 0, null);
        KnowledgeJob active = state(KnowledgeSourceType.DOCUMENT, REPORT, KnowledgeSourceStatus.PROCESSING, 0, null);
        when(index.forSource(KnowledgeSourceType.EMAIL, EMAIL)).thenReturn(Optional.of(stale));
        when(index.forSource(KnowledgeSourceType.DOCUMENT, REPORT)).thenReturn(Optional.of(active));
        when(index.isCurrent(stale)).thenReturn(false);

        StageResult result = stage.run(job(false, null), email());

        assertThat(result).isEqualTo(new Wait(Duration.ofSeconds(10), Duration.ofMinutes(20)));
        verify(index).request(KnowledgeSourceType.EMAIL, EMAIL);
        verify(index, never()).request(KnowledgeSourceType.DOCUMENT, REPORT);
    }

    @Test
    void anUntrackedSourceIsRequestedAndAResumedJobDoesNotRequestAgain() {
        KnowledgeJob pending = state(KnowledgeSourceType.DOCUMENT, REPORT, KnowledgeSourceStatus.PENDING, 0, null);
        when(index.forSource(KnowledgeSourceType.DOCUMENT, REPORT)).thenReturn(Optional.empty());
        when(index.request(KnowledgeSourceType.DOCUMENT, REPORT)).thenReturn(pending);
        WorkflowRow document = new WorkflowRow(UUID.randomUUID(), WorkflowSourceType.DOCUMENT, REPORT, StageStatus.RUNNING,
                WorkflowTrigger.DOCUMENT_UPLOAD, "v1", null, 0, NOW, null, NOW);

        assertThat(stage.run(job(true, NOW.plusSeconds(60)), document)).isInstanceOf(Wait.class);
        Failed timeout = (Failed) stage.run(job(true, NOW.minusSeconds(1)), document);
        assertThat(timeout.code()).isEqualTo("INDEX_TIMEOUT");
        assertThat(timeout.summary()).isEqualTo("Indexing did not finish within PT20M");
        verify(index, org.mockito.Mockito.times(2)).request(KnowledgeSourceType.DOCUMENT, REPORT);
    }

    @Test
    void theEmailItselfMustExistAndIndexButAReportMayFail() {
        org.mockito.Mockito.doThrow(new KnowledgeJobNotFoundException(EMAIL)).when(index).forSource(KnowledgeSourceType.EMAIL, EMAIL);
        Failed gone = (Failed) stage.run(job(true, null), email());
        assertThat(gone).isEqualTo(new Failed("SOURCE_DELETED", "The source no longer exists", false));

        org.mockito.Mockito.doReturn(Optional.of(state(KnowledgeSourceType.EMAIL, EMAIL, KnowledgeSourceStatus.FAILED, 0, null)))
                .when(index).forSource(KnowledgeSourceType.EMAIL, EMAIL);
        org.mockito.Mockito.doReturn(Optional.of(state(KnowledgeSourceType.DOCUMENT, REPORT, KnowledgeSourceStatus.INDEXED, 4, null)))
                .when(index).forSource(KnowledgeSourceType.DOCUMENT, REPORT);
        Failed failed = (Failed) stage.run(job(true, null), email());
        assertThat(failed.code()).isEqualTo("INDEXING_FAILED");
        assertThat(failed.summary()).isEqualTo("Indexing failed");

        org.mockito.Mockito.doReturn(Optional.of(state(KnowledgeSourceType.EMAIL, EMAIL, KnowledgeSourceStatus.INDEXED, 3, null)))
                .when(index).forSource(KnowledgeSourceType.EMAIL, EMAIL);
        org.mockito.Mockito.doReturn(Optional.of(state(KnowledgeSourceType.DOCUMENT, REPORT, KnowledgeSourceStatus.FAILED, 0,
                "PDF text could not be extracted"))).when(index).forSource(KnowledgeSourceType.DOCUMENT, REPORT);
        Done partial = (Done) stage.run(job(true, null), email());
        assertThat(partial.status()).isEqualTo(StageStatus.PARTIAL);
        assertThat(partial.reason()).isEqualTo("SOME_DOCUMENTS_NOT_INDEXED");
        assertThat(partial.counts()).containsEntry("sources", 2).containsEntry("indexed", 1).containsEntry("failed", 1).containsEntry("chunks", 3);
    }

    @Test
    void aDeletedReportIsIgnoredAndSkippedSourcesCount() {
        when(index.forSource(KnowledgeSourceType.EMAIL, EMAIL)).thenReturn(Optional.of(state(KnowledgeSourceType.EMAIL, EMAIL,
                KnowledgeSourceStatus.SKIPPED, 0, null)));
        when(index.forSource(KnowledgeSourceType.DOCUMENT, REPORT)).thenThrow(new KnowledgeJobNotFoundException(REPORT));

        Done done = (Done) stage.run(job(true, null), email());

        assertThat(done.status()).isEqualTo(StageStatus.COMPLETED);
        assertThat(done.counts()).containsEntry("skipped", 1).containsEntry("indexed", 0);
        verify(index, never()).request(any(), any());
    }

    private static WorkflowRow email() {
        return new WorkflowRow(UUID.randomUUID(), WorkflowSourceType.EMAIL, EMAIL, StageStatus.RUNNING, WorkflowTrigger.GMAIL, "v1", null, 0,
                NOW, null, NOW);
    }

    private static KnowledgeJob state(KnowledgeSourceType type, UUID id, KnowledgeSourceStatus status, int chunks, String error) {
        return new KnowledgeJob(UUID.randomUUID(), type, id, status, null, "v1", chunks, null, 1, 3, error, NOW, null, null, null);
    }

    private static ClaimedJob job(boolean resumed, Instant deadline) {
        return new ClaimedJob(UUID.randomUUID(), JobType.INDEX, UUID.randomUUID(), null, 1, 3, deadline, resumed, UUID.randomUUID());
    }
}
