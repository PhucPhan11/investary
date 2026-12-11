package com.investary.automation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.investary.automation.GmailProperties;
import com.investary.automation.application.AutomationExceptions.GmailNotConnectedException;
import com.investary.automation.application.AutomationExceptions.SyncInProgressException;
import com.investary.automation.application.AutomationExceptions.SyncRunNotFoundException;
import com.investary.automation.application.settings.AutomationSettings;
import com.investary.automation.domain.GmailAccountStatus;
import com.investary.automation.domain.SyncRunStatus;
import com.investary.automation.domain.SyncTrigger;
import com.investary.automation.persistence.GmailAccountStore;
import com.investary.automation.persistence.GmailAccountStore.AccountRow;
import com.investary.automation.persistence.GmailMessageStore;
import com.investary.automation.persistence.GmailSyncRunStore;

class GmailSyncServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");
    private static final Duration INTERVAL = Duration.ofMinutes(30);

    private final GmailAccountStore accounts = mock(GmailAccountStore.class);
    private final GmailSyncRunStore runs = mock(GmailSyncRunStore.class);
    private final GmailMessageStore messages = mock(GmailMessageStore.class);
    private final GmailSyncRunner runner = mock(GmailSyncRunner.class);
    private final GmailConnectionService connection = mock(GmailConnectionService.class);
    private final AutomationSettings settings = mock(AutomationSettings.class);
    private final GmailSyncService service = new GmailSyncService(accounts, runs, messages, runner, connection, settings,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(connection.configured()).thenReturn(true);
        when(settings.pollingEnabled()).thenReturn(true);
        when(settings.gmailSync()).thenReturn(new GmailProperties.Sync(true, INTERVAL, 30, 200, 90, Duration.ofMinutes(15), 50));
        when(runs.create(any(), any(), any())).thenAnswer(call -> UUID.randomUUID());
        when(accounts.tryLock(any(), any(), any(), any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        service.destroy();
    }

    @Test
    void aManualSyncNeedsAConnectedAccount() {
        when(accounts.findActive()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.requestSync(SyncTrigger.MANUAL)).isInstanceOf(GmailNotConnectedException.class);

        when(accounts.findActive()).thenReturn(Optional.of(account(UUID.randomUUID(), GmailAccountStatus.RECONNECT_REQUIRED, null)));
        assertThatThrownBy(() -> service.requestSync(SyncTrigger.MANUAL)).isInstanceOf(GmailNotConnectedException.class)
                .hasMessageContaining("reconnect");
        verify(accounts, never()).tryLock(any(), any(), any(), any());
    }

    @Test
    void aManualSyncRunsInTheBackgroundUnderTheAccountLock() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, GmailAccountStatus.CONNECTED, null)));

        UUID runId = service.requestSync(SyncTrigger.MANUAL);

        verify(runs).create(id, SyncTrigger.MANUAL, NOW);
        verify(runner, timeout(5_000)).run(eq(id), eq(runId), any());
    }

    @Test
    void aHeldLockMeansASyncIsAlreadyRunning() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, GmailAccountStatus.CONNECTED, null)));
        when(accounts.tryLock(eq(id), any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.requestSync(SyncTrigger.MANUAL)).isInstanceOf(SyncInProgressException.class);
        verify(runs, never()).create(any(), any(), any());
    }

    @Test
    void aFailureCreatingTheRunReleasesTheLock() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, GmailAccountStatus.CONNECTED, null)));
        when(runs.create(eq(id), any(), any())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> service.requestSync(SyncTrigger.MANUAL)).isInstanceOf(IllegalStateException.class);
        verify(accounts).releaseLock(eq(id), any());
    }

    @Test
    void theSchedulerDoesNothingWhenGmailOrPollingIsOff() {
        when(connection.configured()).thenReturn(false);
        service.runScheduled();
        when(connection.configured()).thenReturn(true);
        when(settings.pollingEnabled()).thenReturn(false);
        service.runScheduled();

        verify(accounts, never()).connectedIds();
    }

    @Test
    void theSchedulerStartsOnlyDueAccountsAndSurvivesFailures() {
        UUID recent = UUID.randomUUID();
        UUID overdue = UUID.randomUUID();
        UUID locked = UUID.randomUUID();
        UUID broken = UUID.randomUUID();
        UUID never = UUID.randomUUID();
        when(accounts.connectedIds()).thenReturn(List.of(recent, overdue, locked, broken, never));
        when(accounts.find(recent)).thenReturn(Optional.of(account(recent, GmailAccountStatus.CONNECTED, NOW.minusSeconds(600))));
        when(accounts.find(overdue)).thenReturn(Optional.of(account(overdue, GmailAccountStatus.CONNECTED, NOW.minus(INTERVAL))));
        when(accounts.find(locked)).thenReturn(Optional.of(account(locked, GmailAccountStatus.CONNECTED, null)));
        when(accounts.find(broken)).thenReturn(Optional.of(account(broken, GmailAccountStatus.CONNECTED, null)));
        when(accounts.find(never)).thenReturn(Optional.empty());
        when(accounts.tryLock(eq(locked), any(), any(), any())).thenReturn(false);
        when(runs.create(eq(broken), any(), any())).thenThrow(new IllegalStateException("db down"));
        when(runs.closeInterrupted(eq(overdue), any(), any())).thenReturn(1);

        service.runScheduled();

        verify(runs, never()).create(eq(recent), any(), any());
        verify(runs).create(overdue, SyncTrigger.SCHEDULED, NOW);
        verify(runs).create(never, SyncTrigger.SCHEDULED, NOW);
        verify(accounts).releaseLock(eq(broken), any());
        verify(runner, timeout(5_000)).run(eq(overdue), any(), any());
        verify(runner, timeout(5_000)).run(eq(never), any(), any());
    }

    @Test
    void aFullSyncQueueFailsTheRunAsBusyAndReleasesTheLock() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        doAnswer(call -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }).when(runner).run(any(), any(), any());
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            when(accounts.find(id)).thenReturn(Optional.empty());
        }
        when(accounts.connectedIds()).thenReturn(ids.subList(0, 1)).thenReturn(ids.subList(1, 6));

        service.runScheduled();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        service.runScheduled(); // one thread busy, four queued, the last one is rejected
        release.countDown();

        verify(runs).finish(any(), eq(null), eq(SyncRunStatus.FAILED), any(), eq(null), eq(null), eq("BUSY"), any(), eq(null), eq(NOW));
        verify(accounts).releaseLock(eq(ids.get(5)), any());
    }

    @Test
    void nextSyncIsOneIntervalAfterTheLastStartButNeverInThePast() {
        assertThat(GmailSyncService.nextSync(null, INTERVAL, NOW)).isEqualTo(NOW);
        assertThat(GmailSyncService.nextSync(NOW.minusSeconds(60), INTERVAL, NOW)).isEqualTo(NOW.minusSeconds(60).plus(INTERVAL));
        assertThat(GmailSyncService.nextSync(NOW.minus(Duration.ofHours(2)), INTERVAL, NOW)).isEqualTo(NOW);
    }

    @Test
    void statusWithoutAnAccountHasNoNextSync() {
        when(accounts.findActive()).thenReturn(Optional.empty());

        GmailSyncService.GmailStatusView status = service.status();

        assertThat(status.account()).isNull();
        assertThat(status.running()).isFalse();
        assertThat(status.importedTotal()).isZero();
        assertThat(status.nextScheduledSyncAt()).isNull();
        assertThat(status.schedulerEnabled()).isTrue();
        assertThat(status.syncIntervalMinutes()).isEqualTo(30);
    }

    @Test
    void statusSchedulesOnlyAConnectedAccount() {
        UUID id = UUID.randomUUID();
        when(accounts.findActive()).thenReturn(Optional.of(account(id, GmailAccountStatus.RECONNECT_REQUIRED, NOW.minusSeconds(60))));
        when(messages.countImported(id)).thenReturn(12L);

        GmailSyncService.GmailStatusView status = service.status();

        assertThat(status.account().grantedScopes()).isEmpty();
        assertThat(status.importedTotal()).isEqualTo(12);
        assertThat(status.nextScheduledSyncAt()).isNull();

        when(accounts.findActive()).thenReturn(Optional.of(account(id, GmailAccountStatus.CONNECTED, NOW.minusSeconds(60))));
        assertThat(service.status().nextScheduledSyncAt()).isEqualTo(NOW.minusSeconds(60).plus(INTERVAL));
    }

    @Test
    void historyClampsPagingAndAnUnknownRunIsNotFound() {
        when(runs.count()).thenReturn(250L);
        when(runs.page(0, 100)).thenReturn(List.of());

        var page = service.history(-3, 1_000);

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(100);
        assertThat(page.totalPages()).isEqualTo(3);
        UUID missing = UUID.randomUUID();
        when(runs.find(missing)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.run(missing)).isInstanceOf(SyncRunNotFoundException.class);
    }

    private static AccountRow account(UUID id, GmailAccountStatus status, Instant lastStarted) {
        return new AccountRow(id, "research@example.invalid", status, new byte[0], "k1", null, NOW.minusSeconds(86_400), null, null, null,
                lastStarted, null, null, null, null, null);
    }
}
