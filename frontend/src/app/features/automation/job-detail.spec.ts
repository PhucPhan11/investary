import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { JobDetail } from '../../core/models/automation.model';
import { JobDetailPage } from './job-detail';
import { job } from '../../testing/automation-fixtures';

function detail(overrides: Partial<JobDetail['job']> = {}): JobDetail {
  return {
    job: job(overrides),
    workflow: {
      id: 'w1',
      sourceType: 'EMAIL',
      sourceId: 'e1',
      status: 'FAILED',
      trigger: 'GMAIL',
      processingVersion: 'w1',
      startedAt: null,
      completedAt: null,
      updatedAt: null,
      importedBeforeAutomation: false,
      stages: [
        { stage: 'EMAIL_IMPORTED', status: 'COMPLETED', reason: null, counts: {}, startedAt: null, completedAt: null },
        { stage: 'KNOWLEDGE_INDEXED', status: 'FAILED', reason: 'INDEXING_FAILED', counts: {}, startedAt: null, completedAt: null },
        { stage: 'PORTFOLIO_MATCHED', status: 'SKIPPED', reason: 'NOT_REACHED', counts: {}, startedAt: null, completedAt: null },
        { stage: 'COMPLETED', status: 'FAILED', reason: null, counts: {}, startedAt: null, completedAt: null },
      ],
      matches: [],
      jobs: [],
    },
    attempts: [
      { attempt: 1, trigger: 'AUTO', startedAt: '2026-11-01T01:00:00Z', finishedAt: '2026-11-01T01:01:00Z', result: 'RETRY_SCHEDULED',
        errorCode: 'AI_TIMEOUT', errorSummary: 'The AI model did not answer in time' },
      { attempt: 2, trigger: 'AUTO', startedAt: '2026-11-01T01:02:00Z', finishedAt: '2026-11-01T01:03:00Z', result: 'FAILED',
        errorCode: 'INDEXING_FAILED', errorSummary: 'Embedding provider offline' },
    ],
  };
}

describe('JobDetailPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [JobDetailPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function render(value: JobDetail) {
    const fixture = TestBed.createComponent(JobDetailPage);
    fixture.componentRef.setInput('id', value.job.id);
    fixture.detectChanges();
    http.expectOne(`/api/v1/automation/jobs/${value.job.id}`).flush(value);
    fixture.detectChanges();
    return fixture;
  }

  it('shows the stages, attempt history and related source', () => {
    const fixture = render(detail());
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.workflow-stages li')).toHaveLength(3);
    expect(el.textContent).toContain('Not reached because an earlier stage failed.');
    expect(el.querySelectorAll('tbody tr')).toHaveLength(2);
    expect(el.textContent).toContain('AI_TIMEOUT: The AI model did not answer in time');
    expect(el.querySelector('a[href="/emails/e1"]')?.textContent).toContain('IMP cập nhật');
  });

  it('retries the job and polls until it finishes', () => {
    const fixture = render(detail());
    const button = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.includes('Retry'));
    (button as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/automation/jobs/j1-0000-0000/retry' }).flush(job({ status: 'PENDING' }));
    http.expectOne('/api/v1/automation/jobs/j1-0000-0000').flush(detail({ status: 'PENDING', retryable: false }));
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('this page refreshes until it finishes');

    vi.advanceTimersByTime(3000);
    http.expectOne('/api/v1/automation/jobs/j1-0000-0000').flush(detail({ status: 'SUCCEEDED', retryable: false, errorCode: null }));
    fixture.detectChanges();
    vi.advanceTimersByTime(10_000);
    http.expectNone('/api/v1/automation/jobs/j1-0000-0000');
  });

  it('explains why a failed job cannot be retried', () => {
    const fixture = render(detail({ retryable: false, retryBlockedReason: 'SOURCE_DELETED', sourceTitle: null }));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('The source was deleted; a retry cannot succeed.');
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.includes('Retry'))).toBe(false);
  });
  it('shows a document job without a workflow, tokens, manual retries and other attempt triggers', () => {
    const value: JobDetail = {
      ...detail({ sourceType: 'DOCUMENT', sourceId: 'd1', sourceTitle: 'fpt.pdf', inputTokens: 1200, outputTokens: null, manualRetries: 1, startedAt: null,
        completedAt: null, errorCode: null, status: 'SUCCEEDED', retryable: false }),
      workflow: null,
      attempts: [
        { attempt: 3, trigger: 'MANUAL_RETRY', startedAt: '2026-11-01T02:00:00Z', finishedAt: null, result: 'RUNNING', errorCode: null, errorSummary: null },
        { attempt: 4, trigger: 'LEASE_RECOVERY', startedAt: '2026-11-01T03:00:00Z', finishedAt: '2026-11-01T03:01:00Z', result: 'SUCCEEDED', errorCode: null, errorSummary: null },
      ],
    } as JobDetail;
    const fixture = render(value);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('a[href="/documents/d1"]')).not.toBeNull();
    expect(el.textContent).toContain('(library document)');
    expect(el.textContent).toContain('1200 in · 0 out');
    expect(el.textContent).toContain('1 manual retry');
    expect(el.querySelector('.workflow-stages')).toBeNull();
    const rows = el.querySelectorAll('tbody tr');
    expect(rows[0].children[0].textContent?.trim()).toBe('—');
    expect(rows[0].textContent).toContain('Manual retry');
    expect(rows[1].textContent).toContain('Lease recovery');
    expect(el.querySelector('.alert--error')).toBeNull();
  });

  it('says when no attempts were recorded and shows an unknown block reason as is', () => {
    const fixture = render({ ...detail({ retryable: false, retryBlockedReason: 'SOMETHING_NEW' }), attempts: [] });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No attempts recorded');
    expect(el.textContent).toContain('SOMETHING_NEW');
  });

  it('reports a refused retry and a load failure', () => {
    const fixture = render(detail());
    const el = fixture.nativeElement as HTMLElement;
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Retry')) as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Retrying');
    http.expectOne({ method: 'POST', url: '/api/v1/automation/jobs/j1-0000-0000/retry' }).flush({ code: 'JOB_NOT_RETRYABLE' }, { status: 409, statusText: 'Conflict' });
    http.expectOne('/api/v1/automation/jobs/j1-0000-0000').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('load the job');
    (el.querySelector('.alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert__close')).toBeNull();
  });
});
