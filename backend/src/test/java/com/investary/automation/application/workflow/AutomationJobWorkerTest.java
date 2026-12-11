package com.investary.automation.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.automation.WorkflowProperties;
import com.investary.automation.application.settings.AutomationSettings;
import com.investary.automation.persistence.AutomationJobQueue;
import com.investary.automation.persistence.AutomationJobQueue.ClaimedJob;

/** One tick of the workflow worker: reconcile missed sources once per interval, recover leases, run claimed jobs. */
class AutomationJobWorkerTest {

    private final AutomationJobQueue queue = mock(AutomationJobQueue.class);
    private final WorkflowJobProcessor processor = mock(WorkflowJobProcessor.class);
    private final WorkflowService workflows = mock(WorkflowService.class);
    private AutomationJobWorker worker;

    @BeforeEach
    void setUp() {
        WorkflowProperties properties = mock(WorkflowProperties.class);
        when(properties.worker()).thenReturn(new WorkflowProperties.Worker(true, 2, Duration.ofSeconds(2), Duration.ofMinutes(10),
                Duration.ofMinutes(5)));
        AutomationSettings settings = mock(AutomationSettings.class);
        when(settings.workerConcurrency()).thenReturn(2);
        worker = new AutomationJobWorker(queue, processor, workflows, properties, settings,
                Clock.fixed(Instant.parse("2026-11-01T00:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void stop() throws InterruptedException {
        worker.destroy();
    }

    @Test
    void claimsUpToTheConcurrencyAndProcessesEachJob() {
        ClaimedJob first = mock(ClaimedJob.class);
        ClaimedJob second = mock(ClaimedJob.class);
        when(workflows.reconcile()).thenReturn(3);
        when(queue.recoverExpired(Duration.ofMinutes(10))).thenReturn(1);
        when(queue.claim(2)).thenReturn(List.of(first, second));

        worker.poll();

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            verify(processor).process(first);
            verify(processor).process(second);
        });
        assertThat(worker.lastPollAt()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
    }

    @Test
    void reconcilesOncePerIntervalAndSurvivesPollingErrors() {
        when(queue.claim(anyInt())).thenThrow(new IllegalStateException("database down")).thenReturn(List.of());

        worker.poll();
        worker.poll();

        verify(workflows, times(1)).reconcile();
        verify(queue, times(2)).claim(anyInt());
        verify(queue, atLeastOnce()).recoverExpired(Duration.ofMinutes(10));
    }
}
