import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { BriefListItem } from '../../core/models/brief.model';
import { BriefList } from './brief-list';

const ITEM: BriefListItem = {
  id: 'b1',
  portfolioId: 'p1',
  portfolioName: 'Danh mục chính',
  triggerType: 'SCHEDULED',
  status: 'PARTIAL',
  researchState: 'PENDING_ONLY',
  periodStart: '2026-10-31T01:00:00Z',
  periodEnd: '2026-11-01T01:00:00Z',
  zone: 'Asia/Ho_Chi_Minh',
  businessDate: '2026-11-01',
  partialPeriod: false,
  generatedAt: '2026-11-01T01:00:05Z',
  revision: 2,
  aiStatus: 'NOT_CONFIGURED',
  evidenceStatus: null,
  newSources: 0,
  pendingSources: 3,
  errorCode: null,
};

describe('BriefList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function create(jobs: unknown[] = []) {
    const fixture = TestBed.createComponent(BriefList);
    fixture.detectChanges();
    http.expectOne('/api/v1/portfolios').flush([{ id: 'p1', name: 'Danh mục chính' }]);
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({ content: jobs, page: 0, size: 5, totalElements: jobs.length, totalPages: 1 });
    return fixture;
  }

  it('lists briefs with their state, counts and revision', () => {
    const fixture = create();
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [ITEM], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('Danh mục chính');
    expect(text).toContain('Research still processing');
    expect(text).toContain('0 / 3');
    expect(text).toContain('rev. 2');
    expect(text).toContain('Partial (no AI part)');
  });

  it('shows the empty and error states', () => {
    const fixture = create();
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No briefs yet');

    (fixture.componentInstance as unknown as { load: (page: number) => void }).load(0);
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ detail: 'down' }, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')).not.toBeNull();
  });

  it('generates a brief for the only portfolio and polls the job until it is done', () => {
    vi.useFakeTimers();
    const fixture = create();
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();

    (fixture.nativeElement.querySelector('form button[type=submit]') as HTMLButtonElement).click();
    const generate = http.expectOne('/api/v1/briefs/generate');
    expect(generate.request.body).toEqual({ portfolioId: 'p1', date: null });
    generate.flush({ id: 'j1', status: 'PENDING', attempts: 0, maxAttempts: 3, periodStart: ITEM.periodStart, periodEnd: ITEM.periodEnd });
    fixture.detectChanges();

    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/briefs/jobs/j1').flush({ id: 'j1', status: 'SUCCEEDED', outcome: 'CREATED', briefId: 'b1' });
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [ITEM], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({ content: [], page: 0, size: 5, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();

    const job = fixture.nativeElement.querySelector('[data-testid=brief-job]') as HTMLElement;
    expect(job.textContent).toContain('Brief ready');
    expect(job.querySelector('a')?.getAttribute('href')).toBe('/briefs/b1');
  });

  it('shows the generation status and retries a failed job', () => {
    vi.useFakeTimers();
    const failed = { id: 'j9', triggerType: 'SCHEDULED', status: 'FAILED', businessDate: '2026-11-01', createdAt: ITEM.generatedAt,
      errorSummary: 'The AI model did not answer in time', attempts: 3, maxAttempts: 3 };
    const fixture = create([failed]);
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    const status = fixture.nativeElement.querySelector('[data-testid=generation-status]') as HTMLElement;
    expect(status.textContent).toContain('The AI model did not answer in time');

    (status.querySelector('button') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/briefs/jobs/j9/retry' }).flush({ ...failed, status: 'PENDING', errorSummary: null });
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({ content: [], page: 0, size: 5, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/briefs/jobs/j9').flush({ ...failed, status: 'SUCCEEDED', outcome: 'CREATED', briefId: 'b1', errorSummary: null });
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [ITEM], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({ content: [], page: 0, size: 5, totalElements: 0, totalPages: 0 });
  });
  const EMPTY_PAGE = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

  function createWith(portfolios: unknown, jobs: unknown) {
    const fixture = TestBed.createComponent(BriefList);
    fixture.detectChanges();
    const p = http.expectOne('/api/v1/portfolios');
    if (portfolios) p.flush(portfolios);
    else p.flush({}, { status: 500, statusText: 'Error' });
    const j = http.expectOne('/api/v1/briefs/jobs?page=0&size=5');
    if (jobs) j.flush(jobs);
    else j.flush({}, { status: 500, statusText: 'Error' });
    return fixture;
  }

  it('shows the general brief scope, partial periods and every kind of recent job', () => {
    const fixture = createWith([], {
      content: [
        { id: 'j1', triggerType: 'MANUAL', status: 'SUCCEEDED', outcome: 'UNCHANGED', businessDate: '2026-11-01', createdAt: ITEM.generatedAt, briefId: 'b1', errorSummary: null },
        { id: 'j2', triggerType: 'REGENERATION', status: 'RUNNING', outcome: null, businessDate: '2026-11-01', createdAt: ITEM.generatedAt, briefId: null, errorSummary: null },
      ],
      page: 0, size: 5, totalElements: 2, totalPages: 1,
    });
    expect(fixture.nativeElement.textContent).toContain('Loading briefs');
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({
      content: [
        { ...ITEM, id: 'b2', portfolioId: null, portfolioName: null, partialPeriod: true, researchState: null, revision: 1 },
        { ...ITEM, id: 'b3', portfolioName: null },
      ],
      page: 0, size: 20, totalElements: 2, totalPages: 1,
    });
    fixture.detectChanges();
    const rows = fixture.nativeElement.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('General brief');
    expect(rows[0].textContent).toContain(', partial');
    expect(rows[0].textContent).toContain('—');
    expect(rows[0].textContent).not.toContain('rev.');
    expect(rows[1].textContent).toContain('Portfolio');
    const jobs = fixture.nativeElement.querySelectorAll('[data-testid=generation-status] li');
    expect(jobs[0].textContent).toContain('Manual');
    expect(jobs[0].textContent).toContain('inputs unchanged');
    expect(jobs[0].querySelector('a[href="/briefs/b1"]')).not.toBeNull();
    expect(jobs[1].textContent).toContain('Regeneration');
    expect(jobs[1].querySelector('a, button')).toBeNull();
    expect((fixture.nativeElement.querySelector('select[name="requestPortfolio"]') as HTMLSelectElement).value).toBe('');
  });

  it('reports failures to load portfolios, the generation status and a refused retry', () => {
    const fixture = createWith(null, null);
    http.expectOne('/api/v1/briefs?page=0&size=20').flush(EMPTY_PAGE);
    fixture.detectChanges();
    const status = fixture.nativeElement.querySelector('[data-testid=generation-status]') as HTMLElement;
    expect(status.querySelector('.alert--error')?.textContent).toContain('generation status');

    (fixture.componentInstance as unknown as { loadJobs: () => void }).loadJobs();
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({
      content: [{ id: 'j9', triggerType: 'SCHEDULED', status: 'FAILED', businessDate: '2026-11-01', createdAt: ITEM.generatedAt, errorSummary: null }],
      page: 0, size: 5, totalElements: 1, totalPages: 1,
    });
    fixture.detectChanges();
    (status.querySelector('button') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/briefs/jobs/j9/retry' }).flush({ code: 'JOB_NOT_RETRYABLE' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(status.querySelector('.alert--error')).not.toBeNull();
  });

  it('filters the list and pages through it', async () => {
    const fixture = create();
    http.expectOne('/api/v1/briefs?page=0&size=20').flush({ content: [ITEM], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    fixture.detectChanges();
    await fixture.whenStable();

    const portfolio = fixture.nativeElement.querySelector('select[name="portfolioId"]') as HTMLSelectElement;
    portfolio.value = 'p1';
    portfolio.dispatchEvent(new Event('change'));
    const filtered = http.expectOne((r) => r.url === '/api/v1/briefs');
    expect(filtered.request.params.get('portfolioId')).toBe('p1');
    filtered.flush({ content: [ITEM], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    fixture.detectChanges();

    const from = fixture.nativeElement.querySelector('input[name="from"]') as HTMLInputElement;
    from.value = '2026-10-01';
    from.dispatchEvent(new Event('input'));
    from.dispatchEvent(new Event('change'));
    const dated = http.expectOne((r) => r.url === '/api/v1/briefs');
    expect(dated.request.params.get('from')).toBe('2026-10-01');
    dated.flush({ content: [ITEM], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    fixture.detectChanges();

    ([...fixture.nativeElement.querySelectorAll('app-pager button')].find((b: HTMLButtonElement) => b.textContent?.includes('Next')) as HTMLButtonElement).click();
    const next = http.expectOne((r) => r.url === '/api/v1/briefs');
    expect(next.request.params.get('page')).toBe('1');
    expect(next.request.params.get('portfolioId')).toBe('p1');
    next.flush({ content: [ITEM], page: 1, size: 20, totalElements: 30, totalPages: 2 });
  });

  it('shows a generation that is still running, then a failure with its brief, and an unchanged result', async () => {
    const fixture = create();
    http.expectOne('/api/v1/briefs?page=0&size=20').flush(EMPTY_PAGE);
    fixture.detectChanges();
    await fixture.whenStable();
    vi.useFakeTimers();
    const form = fixture.nativeElement.querySelector('form') as HTMLFormElement;
    const date = form.querySelector('input[name="requestDate"]') as HTMLInputElement;
    date.value = '2026-11-01';
    date.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(form.querySelector('button[type=submit]')?.textContent).toContain('Generating');
    const generate = http.expectOne('/api/v1/briefs/generate');
    expect(generate.request.body.date).toBe('2026-11-01');
    generate.flush({ id: 'j1', status: 'PENDING', attempts: 0, maxAttempts: 3, periodStart: ITEM.periodStart, periodEnd: ITEM.periodEnd, errorSummary: null });

    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/briefs/jobs/j1').flush({ id: 'j1', status: 'RUNNING', attempts: 2, maxAttempts: 3, periodStart: ITEM.periodStart, periodEnd: ITEM.periodEnd, errorSummary: 'Timed out' });
    fixture.detectChanges();
    const job = () => fixture.nativeElement.querySelector('[data-testid=brief-job]') as HTMLElement;
    expect(job().textContent).toContain('attempt 2/3');
    expect(job().textContent).toContain('last error: Timed out');

    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/briefs/jobs/j1').flush({ id: 'j1', status: 'FAILED', briefId: 'b7', errorSummary: 'The AI model did not answer in time' });
    http.expectOne('/api/v1/briefs?page=0&size=20').flush(EMPTY_PAGE);
    http.expectOne('/api/v1/briefs/jobs?page=0&size=5').flush({ content: [], page: 0, size: 5, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(job().textContent).toContain('Generation failed: The AI model did not answer in time');
    expect(job().querySelector('a[href="/briefs/b7"]')?.textContent).toContain('Details');

    form.dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/briefs/generate').flush({ id: 'j2', status: 'SUCCEEDED', outcome: 'UNCHANGED', briefId: null, errorSummary: null });
    fixture.detectChanges();
    expect(job().textContent).toContain('Nothing changed since the latest brief');
    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/briefs/jobs/j2').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toContain('read the generation status');

    form.dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/briefs/generate').flush({ code: 'BRIEF_DISABLED' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid=brief-job]')).toBeNull();
    expect(form.querySelector('button[type=submit]')?.textContent).toContain('Generate brief');
  });
});
