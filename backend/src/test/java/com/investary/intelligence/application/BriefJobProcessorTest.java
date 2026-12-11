package com.investary.intelligence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.investary.common.error.ApiException;
import com.investary.common.error.ErrorCode;
import com.investary.intelligence.application.BriefGenerator.Draft;
import com.investary.intelligence.application.BriefGenerator.RetryLater;
import com.investary.intelligence.domain.BriefAiStatus;
import com.investary.intelligence.domain.BriefJobOutcome;
import com.investary.intelligence.domain.BriefStatus;
import com.investary.intelligence.domain.BriefTrigger;
import com.investary.intelligence.domain.ResearchState;
import com.investary.intelligence.persistence.BriefJobQueue;
import com.investary.intelligence.persistence.BriefJobQueue.ClaimedJob;
import com.investary.intelligence.persistence.BriefStore;
import com.investary.intelligence.persistence.BriefStore.BriefRow;
import com.investary.intelligence.persistence.BriefStore.NewBrief;

import tools.jackson.databind.json.JsonMapper;

/** Results, retries and failures of one claimed brief job, with the claim-token guard on every write. */
class BriefJobProcessorTest {

    private static final Instant NOW = Instant.parse("2026-11-01T02:00:00Z");
    private static final UUID PORTFOLIO = UUID.randomUUID();

    private final BriefGenerator generator = mock(BriefGenerator.class);
    private final BriefJobQueue queue = mock(BriefJobQueue.class);
    private final BriefStore store = mock(BriefStore.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private BriefJobProcessor processor;

    @BeforeEach
    void setUp() {
        BriefProperties properties = new BriefProperties(true, new BriefProperties.Schedule("0 0 8 * * *", "Asia/Ho_Chi_Minh"),
                Duration.ofHours(12), BriefProperties.NoResearchMode.MINIMAL, 12, 2, 14000, 7, 5, 3, Duration.ofMinutes(1),
                Duration.ofSeconds(5), new BriefProperties.Worker(false, 1, Duration.ofSeconds(1), Duration.ofMinutes(15)));
        processor = new BriefJobProcessor(generator, queue, store, BriefSettings.fixed(properties),
                new TransactionTemplate(mock(PlatformTransactionManager.class)), JsonMapper.builder().build(), events,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(queue.lockClaimed(any())).thenReturn(true);
        when(queue.complete(any(), any(), any(), any(), any())).thenReturn(true);
        when(queue.fail(any(), any(), any(), any())).thenReturn(true);
        when(store.head(any(), any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void aNewBriefIsTheFirstRevisionAndAnnouncedAfterCommit() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenReturn(draft(BriefStatus.COMPLETED));

        processor.process(job);

        NewBrief brief = inserted();
        assertThat(brief.revision()).isEqualTo(1);
        assertThat(brief.rootBriefId()).isEqualTo(brief.id());
        assertThat(brief.previousRevisionId()).isNull();
        assertThat(brief.status()).isEqualTo(BriefStatus.COMPLETED);
        verify(queue).complete(job, BriefJobOutcome.CREATED, brief.id(), 120, 40);
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isInstanceOfSatisfying(BriefGeneratedEvent.class, e -> {
            assertThat(e.briefId()).isEqualTo(brief.id());
            assertThat(e.portfolioId()).isEqualTo(PORTFOLIO);
            assertThat(e.status()).isEqualTo(BriefStatus.COMPLETED);
        });
    }

    @Test
    void aRegenerationAppendsToTheChainOfThePreviousBrief() {
        UUID previous = UUID.randomUUID();
        UUID root = UUID.randomUUID();
        BriefRow head = mock(BriefRow.class);
        when(head.id()).thenReturn(previous);
        when(head.rootBriefId()).thenReturn(root);
        when(head.revision()).thenReturn(3);
        when(store.headOfChain(previous)).thenReturn(Optional.of(head));
        ClaimedJob job = job(BriefTrigger.REGENERATION, 1, previous);
        when(generator.generate(job)).thenReturn(draft(BriefStatus.SKIPPED));

        processor.process(job);

        NewBrief brief = inserted();
        assertThat(brief.revision()).isEqualTo(4);
        assertThat(brief.rootBriefId()).isEqualTo(root);
        assertThat(brief.previousRevisionId()).isEqualTo(previous);
        verify(queue).complete(eq(job), eq(BriefJobOutcome.SKIPPED), eq(brief.id()), any(), any());
    }

    @Test
    void unchangedInputsCompleteWithoutANewRevision() {
        UUID existing = UUID.randomUUID();
        ClaimedJob job = job(BriefTrigger.MANUAL, 1, null);
        when(generator.generate(job)).thenReturn(Draft.unchanged(existing));

        processor.process(job);

        verify(queue).complete(job, BriefJobOutcome.UNCHANGED, existing, null, null);
        verify(store, never()).insert(any(), anyList());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void aWorkerThatLostItsClaimWritesNothing() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenReturn(draft(BriefStatus.COMPLETED));
        when(queue.lockClaimed(job)).thenReturn(false);

        processor.process(job);

        verify(store, never()).insert(any(), anyList());
        verify(queue, never()).complete(any(), any(), any(), any(), any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void aStaleCompletionDoesNotAnnounceTheBrief() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenReturn(draft(BriefStatus.COMPLETED));
        when(queue.complete(any(), any(), any(), any(), any())).thenReturn(false);

        processor.process(job);

        verify(events, never()).publishEvent(any());
    }

    @Test
    void aModelFailureWithAttemptsLeftIsRetriedWithBackoff() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenThrow(new RetryLater("AI_TIMEOUT", "The model did not answer in time"));

        processor.process(job);

        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(queue).retryLater(eq(job), eq("AI_TIMEOUT"), eq("The model did not answer in time"), next.capture());
        assertThat(next.getValue()).isAfter(NOW);
        verify(store, never()).insert(any(), anyList());
    }

    @Test
    void losingARaceForTheSameRevisionIsRetriedThenFails() {
        ClaimedJob first = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(first)).thenThrow(new DataIntegrityViolationException("duplicate"));
        processor.process(first);
        verify(queue).retryLater(eq(first), eq("CONCURRENT_GENERATION"), any(), any());

        ClaimedJob last = job(BriefTrigger.SCHEDULED, 3, null);
        when(generator.generate(last)).thenThrow(new DataIntegrityViolationException("duplicate"));
        processor.process(last);
        NewBrief failed = inserted();
        assertThat(failed.status()).isEqualTo(BriefStatus.FAILED);
        assertThat(failed.errorCode()).isEqualTo("CONCURRENT_GENERATION");
        assertThat(failed.aiStatus()).isEqualTo(BriefAiStatus.FAILED);
        verify(queue).fail(last, "CONCURRENT_GENERATION", "Another generation for the same period finished first", failed.id());
        verify(events).publishEvent(new BriefJobFailedEvent(last.id(), PORTFOLIO, LocalDate.parse("2026-11-01"), "CONCURRENT_GENERATION"));
    }

    @Test
    void aDeletedPortfolioFailsAtOnceWithoutABriefRow() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenThrow(new TestApiException(HttpStatus.NOT_FOUND));

        processor.process(job);

        verify(store, never()).insert(any(), anyList());
        verify(queue).fail(eq(job), eq("SOURCE_DELETED"), eq("The portfolio or brief no longer exists"), isNull());
    }

    @Test
    void serverSideApiErrorsAndDatabaseOutagesAreRetried() {
        ClaimedJob busy = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(busy)).thenThrow(new TestApiException(HttpStatus.TOO_MANY_REQUESTS));
        processor.process(busy);
        verify(queue).retryLater(eq(busy), eq(ErrorCode.INTERNAL_ERROR.name()), any(), any());

        ClaimedJob database = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(database)).thenThrow(new QueryTimeoutException("slow"));
        processor.process(database);
        verify(queue).retryLater(eq(database), eq("DATABASE_UNAVAILABLE"), eq("The database was temporarily unavailable"), any());
    }

    @Test
    void clientSideApiErrorsFailWithoutRetry() {
        ClaimedJob job = job(BriefTrigger.SCHEDULED, 1, null);
        when(generator.generate(job)).thenThrow(new TestApiException(HttpStatus.UNPROCESSABLE_CONTENT));

        processor.process(job);

        verify(queue, never()).retryLater(any(), any(), any(), any());
        assertThat(inserted().errorCode()).isEqualTo(ErrorCode.INTERNAL_ERROR.name());
    }

    @Test
    void unexpectedErrorsAreRetriedUntilTheLastAttemptWithASafeSummary() {
        ClaimedJob last = job(BriefTrigger.SCHEDULED, 3, null);
        when(generator.generate(last)).thenThrow(new IllegalStateException("secret detail https://internal"));
        when(queue.fail(any(), any(), any(), any())).thenReturn(false);

        processor.process(last);

        NewBrief failed = inserted();
        assertThat(failed.errorCode()).isEqualTo("INTERNAL_ERROR");
        assertThat(failed.errorSummary()).isEqualTo("Unexpected error (IllegalStateException)").doesNotContain("secret");
        verify(events, never()).publishEvent(any());
    }

    @Test
    void aFailureAfterTheClaimWasLostWritesNothing() {
        ClaimedJob last = job(BriefTrigger.SCHEDULED, 3, null);
        when(generator.generate(last)).thenThrow(new IllegalStateException("boom"));
        when(queue.lockClaimed(last)).thenReturn(false);

        processor.process(last);

        verify(store, never()).insert(any(), anyList());
        verify(queue, never()).fail(any(), any(), any(), any());
    }

    private NewBrief inserted() {
        ArgumentCaptor<NewBrief> brief = ArgumentCaptor.forClass(NewBrief.class);
        verify(store).insert(brief.capture(), anyList());
        return brief.getValue();
    }

    private static ClaimedJob job(BriefTrigger trigger, int attempt, UUID previous) {
        return new ClaimedJob(UUID.randomUUID(), trigger, PORTFOLIO, Instant.parse("2026-10-31T01:00:00Z"),
                Instant.parse("2026-11-01T01:00:00Z"), "Asia/Ho_Chi_Minh", LocalDate.parse("2026-11-01"), false, previous, "cfg-1", attempt, 3,
                UUID.randomUUID());
    }

    private static Draft draft(BriefStatus status) {
        return new Draft(false, null, status, ResearchState.NEW_RESEARCH, "{}", "[]", BriefAiStatus.COMPLETED, "model", "v1", "fp",
                "{}", "hash", null, null, null, 120, 40, NOW, List.of(), List.of());
    }

    private static final class TestApiException extends ApiException {
        TestApiException(HttpStatus status) {
            super(status, ErrorCode.INTERNAL_ERROR, "Test", "Test failure");
        }
    }
}
