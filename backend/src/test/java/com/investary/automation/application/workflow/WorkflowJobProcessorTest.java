package com.investary.automation.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.investary.automation.WorkflowProperties;
import com.investary.automation.application.notification.NotificationTriggers;
import com.investary.automation.application.settings.AutomationSettings;
import com.investary.automation.application.workflow.StageResult.Done;
import com.investary.automation.application.workflow.StageResult.Failed;
import com.investary.automation.application.workflow.StageResult.NextJob;
import com.investary.automation.application.workflow.StageResult.StageUpdate;
import com.investary.automation.application.workflow.StageResult.Wait;
import com.investary.automation.domain.JobStatus;
import com.investary.automation.domain.JobType;
import com.investary.automation.domain.StageStatus;
import com.investary.automation.domain.WorkflowSourceType;
import com.investary.automation.domain.WorkflowStage;
import com.investary.automation.domain.WorkflowTrigger;
import com.investary.automation.persistence.AutomationJobQueue;
import com.investary.automation.persistence.AutomationJobQueue.ClaimedJob;
import com.investary.automation.persistence.AutomationJobQueue.JobRow;
import com.investary.automation.persistence.WorkflowStore;
import com.investary.automation.persistence.WorkflowStore.StageRow;
import com.investary.automation.persistence.WorkflowStore.WorkflowRow;

import tools.jackson.databind.json.JsonMapper;

class WorkflowJobProcessorTest {

    private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");
    private static final UUID WORKFLOW = new UUID(6, 6);

    private final AutomationJobQueue queue = mock(AutomationJobQueue.class);
    private final WorkflowStore store = mock(WorkflowStore.class);
    private final AutomationSettings settings = mock(AutomationSettings.class);
    private final NotificationTriggers notifications = mock(NotificationTriggers.class);
    private final Handler handler = new Handler(JobType.MATCH);
    private final Handler assess = new Handler(JobType.ASSESS);
    private final Handler index = new Handler(JobType.INDEX);
    private final WorkflowJobProcessor processor = new WorkflowJobProcessor(List.of(handler, assess, index), queue, store, settings,
            new TransactionTemplate(mock(PlatformTransactionManager.class)), JsonMapper.builder().build(), notifications,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        WorkflowRow running = workflow(StageStatus.RUNNING);
        when(store.find(WORKFLOW)).thenReturn(Optional.of(running));
        when(store.lock(WORKFLOW)).thenReturn(Optional.of(running));
        when(queue.isClaimed(any())).thenReturn(true);
        when(queue.complete(any(), any(), any(), any())).thenReturn(true);
        when(queue.fail(any(), any(), any())).thenReturn(true);
        when(settings.workflow()).thenReturn(new WorkflowProperties(true, 3, Duration.ofSeconds(10), Duration.ofSeconds(5),
                Duration.ofMinutes(30), Duration.ofMinutes(60), 10, 50, true, 20, false,
                new WorkflowProperties.Worker(false, 1, Duration.ofSeconds(1), Duration.ofMinutes(10), Duration.ofMinutes(5))));
    }

    @Test
    void aDeletedWorkflowOrALostClaimRunsNothing() {
        when(store.find(WORKFLOW)).thenReturn(Optional.empty());
        processor.process(job(JobType.MATCH, 1, null, false));
        when(store.find(WORKFLOW)).thenReturn(Optional.of(workflow(StageStatus.RUNNING)));
        when(queue.isClaimed(any())).thenReturn(false);
        processor.process(job(JobType.MATCH, 1, null, false));

        assertThat(handler.runs).isZero();
        verify(store, never()).updateStage(any(), any(), any(), any(), any());
    }

    @Test
    void aMatchedStageEnqueuesTheNextJobsAndNotifies() {
        UUID portfolio = UUID.randomUUID();
        handler.result = Done.of(StageStatus.COMPLETED, null, Map.of("portfolios", 1), List.of(new NextJob(JobType.ASSESS, portfolio, "c1")))
                .withStages(List.of(new StageUpdate(WorkflowStage.DOCUMENTS_PROCESSED, StageStatus.SKIPPED, "NO_DOWNLOADS", null)));
        when(queue.hasActiveJobs(WORKFLOW)).thenReturn(true);

        processor.process(job(JobType.MATCH, 1, null, false));

        verify(store).updateStage(WORKFLOW, WorkflowStage.PORTFOLIO_MATCHED, StageStatus.RUNNING, null, null);
        verify(store).updateStage(WORKFLOW, WorkflowStage.DOCUMENTS_PROCESSED, StageStatus.SKIPPED, "NO_DOWNLOADS", null);
        verify(store).updateStage(WORKFLOW, WorkflowStage.PORTFOLIO_MATCHED, StageStatus.COMPLETED, null, "{\"portfolios\":1}");
        verify(queue).enqueue(WORKFLOW, JobType.ASSESS, portfolio, WORKFLOW + ":ASSESS:" + portfolio + ":c1:" + WorkflowService.VERSION, 3,
                WorkflowService.VERSION);
        verify(store).updateStage(WORKFLOW, WorkflowStage.IMPACT_ASSESSED, StageStatus.PENDING, null, null);
        verify(store, never()).updateStatus(any(), any(), any());
        verify(notifications).matched(WORKFLOW);
    }

    @Test
    void aResultAfterTheClaimWasLostIsDiscarded() {
        handler.result = Done.of(StageStatus.COMPLETED, null, null, List.of(NextJob.of(JobType.ASSESS)));
        when(queue.complete(any(), any(), any(), any())).thenReturn(false);

        processor.process(job(JobType.MATCH, 1, null, true));

        verify(store, never()).updateStage(any(), any(), any(), any(), any());
        verify(queue, never()).enqueue(any(), any(), any(), any(), eq(3), any());
        verify(notifications, never()).matched(any());
    }

    @Test
    void aFinishedWorkflowIsReopenedWhileJobsAreActive() {
        when(store.lock(WORKFLOW)).thenReturn(Optional.of(workflow(StageStatus.COMPLETED)));
        when(queue.hasActiveJobs(WORKFLOW)).thenReturn(true);
        index.result = Done.of(StageStatus.COMPLETED, null, Map.of(), List.of(NextJob.of(JobType.MATCH)));

        processor.process(job(JobType.INDEX, 1, null, false));

        verify(queue).enqueue(WORKFLOW, JobType.MATCH, null, WORKFLOW + ":MATCH:" + WorkflowService.VERSION, 3, WorkflowService.VERSION);
        verify(store).updateStatus(WORKFLOW, StageStatus.RUNNING, null);
        verify(store).updateStage(WORKFLOW, WorkflowStage.COMPLETED, StageStatus.PENDING, null, null);
    }

    @Test
    void aWaitKeepsItsDeadlineUnlessAskedToRestartIt() {
        Instant deadline = NOW.plusSeconds(600);
        handler.result = new Wait(Duration.ofSeconds(5), Duration.ofMinutes(30));
        processor.process(job(JobType.MATCH, 1, null, false));
        verify(queue).waitUntil(any(), eq(NOW.plusSeconds(5)), eq(NOW.plus(Duration.ofMinutes(30))));

        processor.process(job(JobType.MATCH, 1, deadline, true));
        verify(queue).waitUntil(any(), eq(NOW.plusSeconds(5)), eq(deadline));

        handler.result = new Wait(Duration.ofSeconds(5), Duration.ofMinutes(45), true);
        processor.process(job(JobType.MATCH, 1, deadline, true));
        verify(queue).waitUntil(any(), eq(NOW.plusSeconds(5)), eq(NOW.plus(Duration.ofMinutes(45))));
    }

    @Test
    void aRetryableFailureIsRetriedWithBackoffUntilTheLastAttempt() {
        handler.result = new Failed("AI_TIMEOUT", null, true);
        processor.process(job(JobType.MATCH, 1, null, false));

        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(queue).retryLater(any(), eq("AI_TIMEOUT"), eq("AI_TIMEOUT"), next.capture());
        assertThat(next.getValue()).isAfter(NOW);
        verify(queue, never()).fail(any(), any(), any());

        processor.process(job(JobType.MATCH, 3, null, false));
        verify(queue).fail(any(), eq("AI_TIMEOUT"), eq("AI_TIMEOUT"));
    }

    @Test
    void anUnexpectedExceptionIsRetriedAsAnInternalError() {
        handler.failure = new IllegalStateException("boom");

        processor.process(job(JobType.MATCH, 1, null, false));

        verify(queue).retryLater(any(), eq("INTERNAL_ERROR"), eq("Unexpected error (IllegalStateException)"), any());
    }

    @Test
    void aPermanentFailureOfAMandatoryStageFailsTheWorkflowAndNotifiesOnce() {
        index.result = new Failed("INDEXING_FAILED", "Text could not be extracted", false);
        when(queue.hasActiveJobs(WORKFLOW)).thenReturn(false);
        StageRow failedIndex = stage(WorkflowStage.KNOWLEDGE_INDEXED, StageStatus.FAILED);
        when(store.stages(WORKFLOW)).thenReturn(
                List.of(failedIndex, stage(WorkflowStage.PORTFOLIO_MATCHED, StageStatus.PENDING), stage(WorkflowStage.COMPLETED, StageStatus.PENDING)),
                List.of(failedIndex, stage(WorkflowStage.PORTFOLIO_MATCHED, StageStatus.SKIPPED), stage(WorkflowStage.COMPLETED, StageStatus.PENDING)));

        processor.process(job(JobType.INDEX, 1, null, false));

        verify(queue).fail(any(), eq("INDEXING_FAILED"), eq("Text could not be extracted"));
        verify(store).updateStage(WORKFLOW, WorkflowStage.KNOWLEDGE_INDEXED, StageStatus.FAILED, "INDEXING_FAILED", null);
        verify(store).updateStage(WORKFLOW, WorkflowStage.PORTFOLIO_MATCHED, StageStatus.SKIPPED, "NOT_REACHED", null);
        verify(store, never()).updateStage(eq(WORKFLOW), eq(WorkflowStage.COMPLETED), eq(StageStatus.SKIPPED), anyString(), any());
        verify(store).updateStatus(WORKFLOW, StageStatus.FAILED, NOW);
        verify(notifications).workflowFailed(WORKFLOW);
    }

    @Test
    void aWorkflowThatHadAlreadyFailedIsNotNotifiedAgain() {
        when(store.lock(WORKFLOW)).thenReturn(Optional.of(workflow(StageStatus.FAILED)));
        index.result = new Failed("INDEXING_FAILED", "x", false);
        when(store.stages(WORKFLOW)).thenReturn(List.of(stage(WorkflowStage.KNOWLEDGE_INDEXED, StageStatus.FAILED)));

        processor.process(job(JobType.INDEX, 1, null, true));

        verify(store).updateStatus(WORKFLOW, StageStatus.FAILED, NOW);
        verify(notifications, never()).workflowFailed(any());
    }

    @Test
    void aFailureAfterTheClaimWasLostChangesNothing() {
        index.result = new Failed("INDEXING_FAILED", "x", false);
        when(queue.fail(any(), any(), any())).thenReturn(false);

        processor.process(job(JobType.INDEX, 1, null, true));

        verify(store, never()).updateStage(any(), any(), any(), any(), any());
        verify(store, never()).lock(any());
    }

    @Test
    void aWorkflowDeletedWhileFinishingIsLeftAlone() {
        when(store.lock(WORKFLOW)).thenReturn(Optional.empty());
        index.result = Done.of(StageStatus.COMPLETED, null, null, List.of());

        processor.process(job(JobType.INDEX, 1, null, true));

        verify(queue, never()).hasActiveJobs(any());
    }

    @Test
    void assessmentsAreSummarisedOnceNoneIsActive() {
        assess.result = Done.of(StageStatus.COMPLETED, "CREATED", null, List.of());
        when(queue.hasActiveJobs(WORKFLOW)).thenReturn(true);

        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.MATCH, JobStatus.SUCCEEDED, null)));
        processor.process(job(JobType.ASSESS, 1, null, false));
        verify(store, never()).updateStage(eq(WORKFLOW), eq(WorkflowStage.IMPACT_ASSESSED), any(), any(), any());

        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.ASSESS, JobStatus.SUCCEEDED, "CREATED"),
                row(JobType.ASSESS, JobStatus.RUNNING, null)));
        processor.process(job(JobType.ASSESS, 1, null, false));
        verify(store).updateStage(WORKFLOW, WorkflowStage.IMPACT_ASSESSED, StageStatus.RUNNING, null, null);

        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.ASSESS, JobStatus.SUCCEEDED, "CREATED"),
                row(JobType.ASSESS, JobStatus.SUCCEEDED, "ALREADY_ASSESSED")));
        processor.process(job(JobType.ASSESS, 1, null, false));
        verify(store).updateStage(WORKFLOW, WorkflowStage.IMPACT_ASSESSED, StageStatus.COMPLETED, null,
                "{\"portfolios\":2,\"created\":1,\"alreadyAssessed\":1,\"skipped\":0,\"failed\":0}");

        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.ASSESS, JobStatus.SUCCEEDED, null),
                row(JobType.ASSESS, JobStatus.SUCCEEDED, "DAILY_LIMIT")));
        processor.process(job(JobType.ASSESS, 1, null, false));
        verify(store).updateStage(eq(WORKFLOW), eq(WorkflowStage.IMPACT_ASSESSED), eq(StageStatus.SKIPPED), eq("DAILY_LIMIT"), anyString());

        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.ASSESS, JobStatus.SUCCEEDED, "SKIPPED_NO_MODEL"),
                row(JobType.ASSESS, JobStatus.FAILED, null)));
        processor.process(job(JobType.ASSESS, 1, null, false));
        verify(store).updateStage(eq(WORKFLOW), eq(WorkflowStage.IMPACT_ASSESSED), eq(StageStatus.PARTIAL), eq("SOME_ASSESSMENTS_FAILED"),
                anyString());
    }

    @Test
    void whenEveryAssessmentFailedTheStageFails() {
        assess.result = new Failed("AI_PROVIDER_ERROR", "down", false);
        when(queue.forWorkflow(WORKFLOW)).thenReturn(List.of(row(JobType.ASSESS, JobStatus.FAILED, null)));
        when(queue.hasActiveJobs(WORKFLOW)).thenReturn(true);

        processor.process(job(JobType.ASSESS, 3, null, false));

        verify(store, never()).updateStage(WORKFLOW, WorkflowStage.IMPACT_ASSESSED, StageStatus.RUNNING, null, null);
        verify(store).updateStage(eq(WORKFLOW), eq(WorkflowStage.IMPACT_ASSESSED), eq(StageStatus.FAILED), eq("ASSESSMENTS_FAILED"),
                anyString());
        verify(store, never()).updateStage(eq(WORKFLOW), eq(WorkflowStage.IMPACT_ASSESSED), eq(StageStatus.FAILED), eq("AI_PROVIDER_ERROR"),
                isNull());
    }

    private static ClaimedJob job(JobType type, int attempts, Instant waitDeadline, boolean resumed) {
        return new ClaimedJob(UUID.randomUUID(), type, WORKFLOW, null, attempts, 3, waitDeadline, resumed, UUID.randomUUID());
    }

    private static WorkflowRow workflow(StageStatus status) {
        return new WorkflowRow(WORKFLOW, WorkflowSourceType.DOCUMENT, UUID.randomUUID(), status, WorkflowTrigger.DOCUMENT_UPLOAD, "1", null, 0,
                NOW, null, NOW);
    }

    private static StageRow stage(WorkflowStage stage, StageStatus status) {
        return new StageRow(stage, status, null, null, null, null, NOW);
    }

    private static JobRow row(JobType type, JobStatus status, String outcome) {
        return new JobRow(UUID.randomUUID(), type, WORKFLOW, UUID.randomUUID(), "k", status, outcome, 1, 3, null, null, null, null, null, null,
                "1", null, null, NOW, NOW);
    }

    private static final class Handler implements StageHandler {
        private final JobType type;
        private StageResult result;
        private RuntimeException failure;
        private int runs;

        Handler(JobType type) {
            this.type = type;
        }

        @Override
        public JobType type() {
            return type;
        }

        @Override
        public StageResult run(ClaimedJob job, WorkflowRow workflow) {
            runs++;
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }
}
