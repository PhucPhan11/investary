import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { GmailStatus, OverviewReport, SyncRun } from '../../core/models/automation.model';
import { AutomationOverview } from './automation-overview';

const CONNECTED: GmailStatus = {
  configured: true,
  account: {
    id: 'a1',
    emailAddress: 'investor@example.com',
    status: 'CONNECTED',
    grantedScopes: [],
    connectedAt: '2026-10-01T00:00:00Z',
    initialSyncCompleted: true,
    lastSyncStartedAt: '2026-11-01T02:00:00Z',
    lastSyncSuccessAt: '2026-11-01T02:01:00Z',
    lastErrorCode: null,
    lastError: null,
  },
  running: false,
  lastRun: null,
  importedTotal: 12,
  schedulerEnabled: true,
  syncIntervalMinutes: 30,
  initialLookbackDays: 30,
  lastFailedSyncAt: '2026-10-30T02:00:00Z',
  nextScheduledSyncAt: '2026-11-01T02:30:00Z',
  schedulerConfigured: true,
};

function report(period: OverviewReport['period'] = '24h'): OverviewReport {
  return {
    period,
    from: '2026-10-31T03:00:00Z',
    to: '2026-11-01T03:00:00Z',
    gmail: CONNECTED,
    metrics: {
      emailsImported: 4,
      emailsProcessed: 3,
      reportsDownloaded: 2,
      documentsIndexed: 5,
      assessmentsCreated: 1,
      failedJobs: 1,
      pendingJobs: 6,
      briefsGenerated: 1,
    },
    health: [
      { component: 'GMAIL', state: 'OPERATIONAL', reason: 'Synced recently', lastActivityAt: null, checkedAt: '2026-11-01T03:00:00Z' },
      { component: 'KNOWLEDGE_INDEXING', state: 'DISABLED', reason: 'No embedding model is configured', lastActivityAt: null,
        checkedAt: '2026-11-01T03:00:00Z' },
    ],
  };
}

describe('AutomationOverview', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AutomationOverview],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function render(status: GmailStatus | null, overview: OverviewReport | 'error', query: Record<string, string> = {}) {
    const fixture = TestBed.createComponent(AutomationOverview);
    for (const [key, value] of Object.entries(query)) {
      fixture.componentRef.setInput(key === 'gmail' ? 'gmail' : key, value);
    }
    fixture.detectChanges();
    http.expectOne('/api/v1/integrations/gmail/status').flush(status);
    http.expectOne('/api/v1/integrations/gmail/sync-history?page=0&size=10').flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    const request = http.expectOne('/api/v1/automation/overview?period=24h');
    if (overview === 'error') {
      request.flush({ detail: 'down' }, { status: 503, statusText: 'Unavailable' });
    } else {
      request.flush(overview);
    }
    fixture.detectChanges();
    return fixture;
  }

  it('shows the connection, next sync, labelled metrics and component health', () => {
    const fixture = render(CONNECTED, report());
    const el = fixture.nativeElement as HTMLElement;

    expect(el.textContent).toContain('investor@example.com');
    expect(el.textContent).toContain('Every 30 minutes');
    expect(el.querySelector('[data-testid=next-sync]')?.textContent).toContain('within a minute');
    expect(el.querySelector('[data-testid=metrics-window]')?.textContent).toContain('Last 24 hours');
    expect(el.textContent).toContain('Pending jobs (now)');
    const health = Array.from(el.querySelectorAll('.health-list__item')).map((li) => li.textContent);
    expect(health[0]).toContain('Gmail connection');
    expect(health[0]).toContain('Operational');
    expect(health[1]).toContain('No embedding model is configured');
    expect(health[1]).toContain('Disabled');
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.includes('Sync now'))).toBe(true);
  });

  it('switches the metrics period', () => {
    const fixture = render(CONNECTED, report());
    const button = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.tabs__tab')).find((b) => b.textContent?.trim() === '7d');
    (button as HTMLButtonElement).click();
    http.expectOne('/api/v1/automation/overview?period=7d').flush(report('7d'));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid=metrics-window]')?.textContent).toContain('Last 7 days');
  });

  it('never reports a component as operational when the backend cannot be reached', () => {
    const fixture = render(CONNECTED, 'error');
    const el = fixture.nativeElement as HTMLElement;
    const states = Array.from(el.querySelectorAll('.health-list__item')).map((li) => li.textContent ?? '');
    expect(states).toHaveLength(5);
    expect(states.every((s) => s.includes('Unavailable'))).toBe(true);
    expect(el.querySelector('.alert--error')).not.toBeNull();
  });

  it('explains a missing configuration and shows the OAuth callback error', () => {
    const fixture = render({ ...CONNECTED, configured: false, account: null }, report(), { gmail: 'error', reason: 'ACCESS_DENIED' });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Gmail is not configured');
    expect(el.textContent).toContain('Access was not granted in Google.');
  });
  function run(overrides: Partial<SyncRun> = {}): SyncRun {
    return {
      id: 'run1', trigger: 'SCHEDULED', mode: 'INCREMENTAL', status: 'SUCCEEDED', startedAt: '2026-11-01T02:00:00Z', finishedAt: '2026-11-01T02:01:00Z',
      listed: 5, imported: 3, duplicates: 1, notImported: 1, skipped: 1, rejected: 0, errorCode: null, errorMessage: null, warning: null, ...overrides,
    } as SyncRun;
  }

  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
  }

  function seam(fixture: { componentInstance: AutomationOverview }) {
    return fixture.componentInstance as unknown as { navigateTo: (url: string) => void };
  }

  it('shows the last run, the scheduler state and the sync history with paging', () => {
    const fixture = TestBed.createComponent(AutomationOverview);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Loading Gmail status');
    expect(el.textContent).toContain('Loading metrics');
    http.expectOne('/api/v1/integrations/gmail/status').flush({
      ...CONNECTED, schedulerEnabled: false, nextScheduledSyncAt: null, schedulerConfigured: false, lastFailedSyncAt: null,
      account: { ...CONNECTED.account!, lastSyncSuccessAt: null, lastError: 'Quota exceeded' },
      lastRun: run({ warning: 'Some messages were too large', status: 'PARTIAL' }),
    });
    http.expectOne('/api/v1/integrations/gmail/sync-history?page=0&size=10').flush({
      content: [run({ trigger: 'MANUAL', mode: null, status: 'PARTIAL', errorMessage: 'Two messages failed' }), run({ id: 'run2', warning: 'Large mailbox' })],
      page: 0, size: 10, totalElements: 12, totalPages: 2,
    });
    http.expectOne('/api/v1/automation/overview?period=24h').flush({ ...report(), health: [{ ...report().health[0], lastActivityAt: '2026-11-01T02:00:00Z' }] });
    fixture.detectChanges();

    expect(el.textContent).toContain('Never');
    expect(el.textContent).toContain('None');
    expect(el.textContent).toContain('Scheduler disabled in the configuration');
    expect(el.textContent).toContain('Manual only');
    expect(el.textContent).toContain('Last sync failed: Quota exceeded');
    expect(el.querySelector('[data-testid=last-run]')?.textContent).toContain('Some messages were too large');
    expect(el.textContent).toContain('Last activity');
    const rows = el.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('Manual');
    expect(rows[0].textContent).toContain('Two messages failed');
    expect(rows[1].textContent).toContain('Scheduled');
    expect(rows[1].textContent).toContain('Large mailbox');

    ([...el.querySelectorAll('app-pager button')].find((b) => b.textContent?.includes('Next')) as HTMLButtonElement).click();
    http.expectOne('/api/v1/integrations/gmail/sync-history?page=1&size=10').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('sync history');
  });

  it('says when polling is off and when no account is connected, and starts the Google consent flow', () => {
    const fixture = render({ ...CONNECTED, nextScheduledSyncAt: null }, report());
    expect(fixture.nativeElement.textContent).toContain('None (automatic polling is off)');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [AutomationOverview], providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
    const disconnected = render({ ...CONNECTED, account: null }, report());
    const el = disconnected.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No Gmail account is connected');
    expect(el.textContent).toContain('No syncs yet');
    const navigate = vi.spyOn(seam(disconnected), 'navigateTo').mockImplementation(() => undefined);

    button(el, 'Connect Gmail').click();
    http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/connect' }).flush({}, { status: 503, statusText: 'Unavailable' });
    disconnected.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('start the Gmail connection');
    expect(button(el, 'Connect Gmail').disabled).toBe(false);

    button(el, 'Connect Gmail').click();
    http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/connect' }).flush({ authorizationUrl: 'https://accounts.example.test/consent' });
    expect(navigate).toHaveBeenCalledWith('https://accounts.example.test/consent');
  });

  it('asks to reconnect when Google revoked access', () => {
    const fixture = render({ ...CONNECTED, account: { ...CONNECTED.account!, status: 'RECONNECT_REQUIRED', lastError: 'invalid_grant' } }, report());
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('no longer accepts Investary');
    expect(el.textContent).toContain('invalid_grant');
    expect(button(el, 'Reconnect Gmail')).toBeTruthy();
    expect(button(el, 'Sync now')).toBeUndefined();
  });

  it('confirms the Gmail connection from the OAuth callback and removes it from the address bar', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = render(CONNECTED, report(), { gmail: 'connected' });
    expect(fixture.nativeElement.querySelector('.alert--success')?.textContent).toContain('Gmail connected');
    expect(navigate).toHaveBeenCalledWith([], { queryParams: {}, replaceUrl: true });

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [AutomationOverview], providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
    const unknown = render(CONNECTED, report(), { gmail: 'error', reason: 'SOMETHING_NEW' });
    expect(unknown.nativeElement.textContent).toContain('Google reported an error');
  });

  it('starts a sync, polls while it runs and refreshes runs and metrics when it ends', () => {
    vi.useFakeTimers();
    try {
      const fixture = render(CONNECTED, report());
      const el = fixture.nativeElement as HTMLElement;
      button(el, 'Sync now').click();
      fixture.detectChanges();
      expect(button(el, 'Sync now').disabled).toBe(true);
      http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/sync' }).flush({ runId: 'run9' });
      http.expectOne('/api/v1/integrations/gmail/status').flush({ ...CONNECTED, running: true });
      http.expectOne('/api/v1/integrations/gmail/sync-history?page=0&size=10').flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
      fixture.detectChanges();
      expect(el.querySelector('.alert--success')?.textContent).toContain('Sync started');
      expect(button(el, 'Syncing…').disabled).toBe(true);

      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/integrations/gmail/status').flush({ ...CONNECTED, running: true });
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/integrations/gmail/status').flush(CONNECTED);
      http.expectOne('/api/v1/integrations/gmail/sync-history?page=0&size=10').flush({ content: [run()], page: 0, size: 10, totalElements: 1, totalPages: 1 });
      http.expectOne('/api/v1/automation/overview?period=24h').flush(report());
      fixture.detectChanges();
      expect(el.querySelectorAll('tbody tr').length).toBe(1);
      vi.advanceTimersByTime(5000);
      http.expectNone('/api/v1/integrations/gmail/status');
      fixture.destroy();
    } finally {
      vi.useRealTimers();
    }
  });

  it('reports a refused sync and a failed status refresh', () => {
    const fixture = render(CONNECTED, report());
    const el = fixture.nativeElement as HTMLElement;
    button(el, 'Sync now').click();
    http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/sync' }).flush({ code: 'SYNC_RUNNING' }, { status: 409, statusText: 'Conflict' });
    http.expectOne('/api/v1/integrations/gmail/status').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('Gmail status');
  });

  it('disconnects only after confirmation and refreshes the status and metrics', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const fixture = render(CONNECTED, report());
    const el = fixture.nativeElement as HTMLElement;
    button(el, 'Disconnect').click();
    http.expectNone('/api/v1/integrations/gmail/disconnect');

    confirm.mockReturnValue(true);
    button(el, 'Disconnect').click();
    http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/disconnect' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('disconnect Gmail');

    button(el, 'Disconnect').click();
    http.expectOne({ method: 'POST', url: '/api/v1/integrations/gmail/disconnect' }).flush(null);
    http.expectOne('/api/v1/integrations/gmail/status').flush({ ...CONNECTED, account: null });
    http.expectOne('/api/v1/automation/overview?period=24h').flush(report());
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('Gmail disconnected');
    expect(button(el, 'Connect Gmail')).toBeTruthy();

    button(el, 'Refresh').click();
    http.expectOne('/api/v1/automation/overview?period=24h').flush(report());
    confirm.mockRestore();
  });
});
