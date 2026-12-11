package com.investary.knowledge.index;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.investary.knowledge.KnowledgeProperties;
import com.investary.knowledge.TestKnowledgeProperties;
import com.investary.knowledge.embedding.EmbeddingService;
import com.investary.knowledge.index.KnowledgeIndexQueue.ClaimedSource;

/** One polling tick of the indexing worker: reconcile, recover, claim within the free capacity, survive failures. */
class KnowledgeIndexWorkerTest {

    private final KnowledgeIndexQueue queue = mock(KnowledgeIndexQueue.class);
    private final KnowledgeIndexProcessor processor = mock(KnowledgeIndexProcessor.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private KnowledgeIndexWorker worker;

    @AfterEach
    void stop() throws InterruptedException {
        worker.destroy();
    }

    private KnowledgeIndexWorker worker(boolean autoIndex) {
        KnowledgeProperties d = TestKnowledgeProperties.defaults();
        KnowledgeProperties properties = new KnowledgeProperties(autoIndex, d.embedding(), d.chunking(), d.email(), d.pdf(), d.worker(),
                d.search(), d.assistant());
        worker = new KnowledgeIndexWorker(queue, processor, embeddings, properties,
                Clock.fixed(Instant.parse("2026-11-01T00:00:00Z"), ZoneOffset.UTC));
        return worker;
    }

    @Test
    void withoutAnEmbeddingModelSourcesAreTrackedButNothingIsClaimed() {
        when(embeddings.isAvailable()).thenReturn(false);
        when(queue.trackMissing(3)).thenReturn(4);

        worker(true).poll();

        verify(queue).trackMissing(3);
        verify(queue, never()).claim(anyInt());
        assertThat(worker.lastPollAt()).isNotNull();
    }

    @Test
    void reconcilesOnlyOncePerIntervalAndNotWithoutAutoIndex() {
        when(embeddings.isAvailable()).thenReturn(false);
        KnowledgeIndexWorker auto = worker(true);
        auto.poll();
        auto.poll();
        verify(queue, times(1)).trackMissing(3);

        worker = worker(false);
        worker.poll();
        verify(queue, times(1)).trackMissing(3);
    }

    @Test
    void claimedSourcesAreProcessedAndAFailingJobDoesNotStopTheWorker() {
        when(embeddings.isAvailable()).thenReturn(true);
        when(queue.recoverExpired(Duration.ofMinutes(15))).thenReturn(2);
        ClaimedSource failing = mock(ClaimedSource.class);
        ClaimedSource next = mock(ClaimedSource.class);
        when(queue.claim(1)).thenReturn(List.of(failing)).thenReturn(List.of(next)).thenReturn(List.of());
        doThrow(new IllegalStateException("boom")).when(processor).process(failing);

        KnowledgeIndexWorker running = worker(true);
        running.poll();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(processor).process(failing));
        // The failed job freed its slot: a later poll claims and processes the next source.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            running.poll();
            verify(processor, atLeastOnce()).process(next);
        });
        verify(queue, atLeastOnce()).recoverExpired(Duration.ofMinutes(15));
    }

    @Test
    void aPollingErrorIsLoggedAndTheNextPollRunsAgain() {
        when(embeddings.isAvailable()).thenReturn(true);
        when(queue.claim(anyInt())).thenThrow(new IllegalStateException("database down")).thenReturn(List.of());

        KnowledgeIndexWorker running = worker(true);
        running.poll();
        running.poll();

        verify(queue, times(2)).claim(anyInt());
    }
}
