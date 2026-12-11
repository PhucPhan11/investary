package com.investary.intelligence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.investary.intelligence.persistence.BriefJobQueue;
import com.investary.intelligence.persistence.BriefJobQueue.ClaimedJob;

/** One tick of the brief worker: enqueue due scheduled briefs, recover leases, run claimed jobs. */
class BriefJobWorkerTest {

    private final BriefScheduler scheduler = mock(BriefScheduler.class);
    private final BriefJobQueue queue = mock(BriefJobQueue.class);
    private final BriefJobProcessor processor = mock(BriefJobProcessor.class);
    private final BriefJobWorker worker = new BriefJobWorker(scheduler, queue, processor, new BriefProperties(true,
            new BriefProperties.Schedule("0 0 8 * * *", "Asia/Ho_Chi_Minh"), Duration.ofHours(12), BriefProperties.NoResearchMode.MINIMAL,
            12, 2, 14000, 7, 5, 3, Duration.ofMinutes(1), Duration.ofSeconds(5),
            new BriefProperties.Worker(true, 2, Duration.ofSeconds(30), Duration.ofMinutes(15))));

    @AfterEach
    void stop() throws InterruptedException {
        worker.destroy();
    }

    @Test
    void enqueuesDueBriefsThenProcessesClaimedJobs() {
        ClaimedJob job = mock(ClaimedJob.class);
        when(queue.recoverExpired(Duration.ofMinutes(15))).thenReturn(1);
        when(queue.claim(2)).thenReturn(List.of(job));

        worker.poll();

        verify(scheduler).enqueueDue();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(processor).process(job));
        assertThat(worker.lastPollAt()).isNotNull();
    }

    @Test
    void aSchedulingErrorSkipsTheTickButNotTheNextOne() {
        when(scheduler.enqueueDue()).thenThrow(new IllegalStateException("bad cron")).thenReturn(0);
        when(queue.claim(anyInt())).thenReturn(List.of());

        worker.poll();
        worker.poll();

        verify(scheduler, times(2)).enqueueDue();
        verify(queue, times(1)).claim(anyInt());
    }
}
