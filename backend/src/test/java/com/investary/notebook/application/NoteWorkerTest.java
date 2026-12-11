package com.investary.notebook.application;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.notebook.persistence.NoteQueue;
import com.investary.notebook.persistence.NoteQueue.ClaimedNote;

/** The note worker runs one note at a time: while a note is generating, a poll claims nothing. */
class NoteWorkerTest {

    private final NoteQueue queue = mock(NoteQueue.class);
    private final NoteJobProcessor processor = mock(NoteJobProcessor.class);
    private NoteWorker worker;

    @BeforeEach
    void setUp() {
        NotebookProperties properties = mock(NotebookProperties.class);
        when(properties.worker()).thenReturn(new NotebookProperties.Worker(true, Duration.ofSeconds(5), Duration.ofMinutes(10)));
        worker = new NoteWorker(queue, processor, properties);
    }

    @AfterEach
    void stop() throws InterruptedException {
        worker.destroy();
    }

    @Test
    void aSecondPollWaitsForTheRunningNote() throws Exception {
        ClaimedNote note = mock(ClaimedNote.class);
        CountDownLatch release = new CountDownLatch(1);
        when(queue.recoverExpired(Duration.ofMinutes(10))).thenReturn(1);
        when(queue.claim(1)).thenReturn(List.of(note)).thenReturn(List.of());
        doAnswer(invocation -> release.await(5, TimeUnit.SECONDS)).when(processor).process(note);

        worker.poll();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> verify(processor).process(note));
        worker.poll();
        verify(queue, times(1)).claim(1);

        release.countDown();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            worker.poll();
            verify(queue, times(2)).claim(1);
        });
    }

    @Test
    void anEmptyQueueOrAPollingErrorLeavesTheWorkerIdle() {
        when(queue.claim(anyInt())).thenReturn(List.of()).thenThrow(new IllegalStateException("database down")).thenReturn(List.of());

        worker.poll();
        worker.poll();
        worker.poll();

        verify(queue, times(3)).claim(1);
        verify(processor, never()).process(org.mockito.ArgumentMatchers.any());
    }
}
