import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { Brief } from '../../core/models/brief.model';
import { BriefDetail } from './brief-detail';

export function brief(overrides: Partial<Brief> = {}): Brief {
  return {
    id: 'b1',
    portfolioId: 'p1',
    portfolioName: 'Danh mục chính',
    briefType: 'DAILY',
    triggerType: 'SCHEDULED',
    status: 'COMPLETED',
    researchState: 'NEW_RESEARCH',
    periodStart: '2026-10-31T01:00:00Z',
    periodEnd: '2026-11-01T01:00:00Z',
    zone: 'Asia/Ho_Chi_Minh',
    businessDate: '2026-11-01',
    partialPeriod: false,
    generatedAt: '2026-11-01T01:00:05Z',
    sourceCutoff: '2026-11-01T01:00:05Z',
    language: 'vi',
    sections: [
      {
        key: 'PORTFOLIO_UPDATES',
        title: 'Cập nhật cho danh mục của tôi',
        note: null,
        evidenceStatus: 'SUPPORTED',
        items: [
          {
            kind: 'SOURCE_CLAIM',
            text: 'FPT: TCBS — «Báo cáo FPT». Trích nguồn: “<b>Lợi nhuận</b> tăng” [S1]',
            evidenceStatus: 'SUPPORTED',
            citations: ['S1'],
            symbol: 'FPT',
            relevance: 'DIRECT',
            publishedOn: '2026-10-30',
            dateBasis: 'PUBLISHED',
            brokerage: 'TCBS',
            assessmentId: null,
          },
          {
            kind: 'AI_INTERPRETATION',
            text: 'Lợi nhuận FPT tăng [S1, S2].',
            evidenceStatus: 'PARTIAL',
            citations: ['S1', 'S2'],
            symbol: 'FPT',
            relevance: null,
            publishedOn: null,
            dateBasis: null,
            brokerage: null,
            assessmentId: null,
          },
        ],
      },
    ],
    citations: [
      {
        label: 'S1',
        role: 'CITED',
        sourceType: 'DOCUMENT',
        sourceId: 'd1',
        title: 'Báo cáo FPT',
        brokerage: 'TCBS',
        publishedOn: '2026-10-30',
        dateBasis: 'PUBLISHED',
        sentAt: null,
        importedAt: '2026-10-31T04:00:00Z',
        indexedAt: '2026-10-31T05:00:00Z',
        pageStart: 1,
        pageEnd: 1,
        section: null,
        location: 'trang 1',
        excerpt: 'Lợi nhuận tăng',
        symbols: ['FPT'],
        relevance: 'DIRECT',
        oldPublication: false,
        lateArrival: false,
        receivedVia: [],
      },
      {
        label: 'S2',
        role: 'CITED',
        sourceType: 'EMAIL',
        sourceId: 'e1',
        title: 'Email SSI',
        brokerage: 'SSI',
        publishedOn: '2026-08-01',
        dateBasis: 'EMAIL_SENT',
        sentAt: '2026-08-01T02:00:00Z',
        importedAt: '2026-10-31T04:00:00Z',
        indexedAt: '2026-10-31T05:00:00Z',
        pageStart: null,
        pageEnd: null,
        section: 'Nội dung',
        location: 'Nội dung',
        excerpt: 'Email',
        symbols: ['FPT'],
        relevance: 'DIRECT',
        oldPublication: true,
        lateArrival: false,
        receivedVia: [],
      },
    ],
    pendingSources: [
      {
        role: 'PENDING',
        sourceType: 'DOCUMENT',
        sourceId: 'd9',
        title: 'Đang chờ.pdf',
        brokerage: null,
        publishedOn: null,
        dateBasis: null,
        sentAt: null,
        importedAt: '2026-10-31T06:00:00Z',
        indexedAt: null,
        state: 'PROCESSING',
      },
    ],
    omittedSources: [],
    limitations: [{ code: 'OLD_PUBLICATION', message: 'Cũ' }],
    aiStatus: 'COMPLETED',
    model: 'fake:scripted',
    promptVersion: 'd1',
    configVersion: 'b-1',
    evidenceStatus: 'PARTIAL',
    errorCode: null,
    errorSummary: null,
    inputTokens: null,
    outputTokens: null,
    revision: 1,
    rootBriefId: 'b1',
    previousRevisionId: null,
    revisions: [{ id: 'b1', revision: 1, triggerType: 'SCHEDULED', status: 'COMPLETED', generatedAt: '2026-11-01T01:00:05Z' }],
    disclaimer: 'Không phải khuyến nghị.',
    ...overrides,
  };
}

describe('BriefDetail', () => {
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

  async function render(value: Brief) {
    const fixture = TestBed.createComponent(BriefDetail);
    fixture.componentRef.setInput('id', value.id);
    fixture.detectChanges();
    http.expectOne(`/api/v1/briefs/${value.id}`).flush(value);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('renders items as plain text with citation buttons and item kinds', async () => {
    const fixture = await render(brief());
    const element: HTMLElement = fixture.nativeElement;

    const items = element.querySelectorAll('.brief-item__text');
    // Source text that looks like HTML stays text.
    expect(items[0].textContent).toContain('<b>Lợi nhuận</b>');
    expect(items[0].querySelector('b')).toBeNull();
    expect(Array.from(items[1].querySelectorAll('button.cite')).map((b) => b.textContent?.trim())).toEqual(['S1', 'S2']);
    expect(element.textContent).toContain('AI interpretation');
    expect(element.textContent).toContain('From source');
    expect(element.textContent).toContain('Partially supported');
  });

  it('opens a citation with its dates and links to the source', async () => {
    const fixture = await render(brief());
    const element: HTMLElement = fixture.nativeElement;

    (element.querySelectorAll('.brief-item__text button.cite')[2] as HTMLButtonElement).click();
    fixture.detectChanges();

    const active = element.querySelector('.source--active')!;
    expect(active.textContent).toContain('Email SSI');
    expect(active.textContent).toContain('Email date');
    expect(active.textContent).toContain('Older research');
    expect(active.querySelector('blockquote')?.textContent).toContain('Email');
    expect(active.querySelector('a')?.getAttribute('href')).toBe('/emails/e1');
    expect(element.querySelector('.sources a')?.getAttribute('href')).toBe('/documents/d1');
    expect(element.textContent).toContain('being indexed');
  });

  it('shows the period, freshness and limitations, and scrolls a clicked citation into view', async () => {
    const fixture = await render(brief());
    vi.useFakeTimers();
    const element: HTMLElement = fixture.nativeElement;

    const facts = element.querySelector('[data-testid=brief-facts]')!;
    expect(facts.textContent).toContain('Asia/Ho_Chi_Minh');
    expect(facts.querySelector('[data-testid=freshness]')?.textContent).toContain('2 source(s) published');
    expect(facts.querySelector('[data-testid=freshness]')?.textContent).toContain('1 older research');
    expect(facts.querySelector('[data-testid=limitations]')?.textContent).toContain('Cũ');
    expect(facts.textContent).toContain('not real-time market data');

    const target = element.querySelector('#source-S2') as HTMLElement;
    const scroll = vi.fn();
    target.scrollIntoView = scroll;
    (element.querySelectorAll('.brief-item__text button.cite')[2] as HTMLButtonElement).click();
    fixture.detectChanges();
    vi.runAllTimers();
    expect(scroll).toHaveBeenCalled();
    expect(target.classList).toContain('source--active');
    vi.useRealTimers();
  });

  it('shows a failed brief and its safe error', async () => {
    const fixture = await render(brief({ status: 'FAILED', sections: [], citations: [], pendingSources: [], errorCode: 'INTERNAL_ERROR', errorSummary: 'Unexpected error' }));

    expect(fixture.nativeElement.textContent).toContain('This generation failed: Unexpected error');
  });

  it('regenerates and reports unchanged inputs', async () => {
    const fixture = await render(brief());
    // Fake timers only after rendering: whenStable() hangs with fake timers.
    vi.useFakeTimers();
    try {
      (fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement).click();
      http.expectOne('/api/v1/briefs/b1/regenerate').flush({ id: 'j1', status: 'PENDING', attempts: 0, maxAttempts: 3 });
      fixture.detectChanges();
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/briefs/jobs/j1').flush({ id: 'j1', status: 'SUCCEEDED', outcome: 'UNCHANGED', briefId: 'b1' });
      fixture.detectChanges();

      expect(fixture.nativeElement.textContent).toContain('no new revision was created');
    } finally {
      vi.useRealTimers();
    }
  });
  it('shows a load error', () => {
    const fixture = TestBed.createComponent(BriefDetail);
    fixture.componentRef.setInput('id', 'b404');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading brief');
    http.expectOne('/api/v1/briefs/b404').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(fixture.nativeElement.textContent).not.toContain('Loading brief');
  });

  it('shows a general partial brief without sources, a missing AI part, tokens and other revisions', async () => {
    const fixture = await render(brief({
      portfolioId: null, portfolioName: null, partialPeriod: true, researchState: null, sections: [], citations: [], pendingSources: [],
      omittedSources: [
        { role: 'OMITTED', sourceType: 'EMAIL', sourceId: null, title: null, brokerage: null, publishedOn: null, dateBasis: null, sentAt: null,
          importedAt: '2026-10-31T06:00:00Z', indexedAt: null, state: null } as never,
      ],
      limitations: [], errorCode: 'AI_TIMEOUT', errorSummary: 'The AI model did not answer in time', model: null, inputTokens: 1200, outputTokens: null,
      revision: 2,
      revisions: [
        { id: 'b0', revision: 1, triggerType: 'SCHEDULED', status: 'COMPLETED', generatedAt: '2026-11-01T01:00:05Z' },
        { id: 'b1', revision: 2, triggerType: 'REGENERATION', status: 'PARTIAL', generatedAt: '2026-11-01T02:00:05Z' },
      ],
    }));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('General brief');
    expect(el.textContent).toContain('partial period');
    expect(el.textContent).toContain('The AI part is missing (AI_TIMEOUT): The AI model did not answer in time');
    expect(el.querySelector('[data-testid=freshness]')?.textContent).toContain('No dated sources');
    expect(el.querySelector('[data-testid=limitations]')).toBeNull();
    expect(el.textContent).toContain('This brief has no content.');
    expect(el.textContent).toContain('(deleted source)');
    expect(el.textContent).toContain('left out by the source or length limits');
    expect(el.textContent).toContain('tokens reported by the provider: 1200 in / — out');
    expect(el.querySelector('a[href="/briefs/b0"]')?.textContent).toContain('Revision 1');
    expect(el.querySelector('.brief-items strong')?.textContent).toContain('Revision 2');
    expect(el.textContent).toContain('No new sources in this period.');
  });

  it('marks late, undated and deleted citations and links assessments to the portfolio', async () => {
    const base = brief();
    const fixture = await render(brief({
      sections: [{ ...base.sections[0], note: 'Chỉ nguồn mới', evidenceStatus: null, items: [{ ...base.sections[0].items[0], kind: 'PORTFOLIO_FACT', assessmentId: 'a1', text: 'FPT chiếm 40% [S3]' }] }],
      citations: [
        { ...base.citations[0], label: 'S3', sourceId: null, title: null, publishedOn: null, lateArrival: true, brokerage: null, location: null, sentAt: '2026-10-31T01:00:00Z' },
      ],
      pendingSources: [{ ...base.pendingSources[0], sourceType: 'EMAIL', sourceId: 'e5', title: null, state: 'MYSTERY' }],
    }));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Chỉ nguồn mới');
    expect(el.textContent).toContain('Investary data');
    expect(el.querySelector('.brief-item a[href="/portfolios/p1"]')).not.toBeNull();
    const freshness = el.querySelector('[data-testid=freshness]')?.textContent ?? '';
    expect(freshness).toContain('1 late arrival(s)');
    expect(freshness).toContain('1 without a publication date');
    expect(el.textContent).toContain('Late arrival');
    expect(el.textContent).toContain('No publication date');
    expect(el.querySelector('.source .source__title')?.textContent).toContain('(deleted source)');
    expect(el.querySelector('a[href="/emails/e5"]')?.textContent).toContain('(no title)');
    expect(el.textContent).toContain('MYSTERY');

    (el.querySelector('.source__head button.cite') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.source--active')?.textContent).toContain('Sent');
  });

  it('follows a regeneration to its new revision and reports failures', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = await render(brief());
    vi.useFakeTimers();
    try {
      const regenerate = fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement;
      regenerate.click();
      http.expectOne('/api/v1/briefs/b1/regenerate').flush({ code: 'BRIEF_DISABLED' }, { status: 409, statusText: 'Conflict' });
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
      expect(regenerate.disabled).toBe(false);

      regenerate.click();
      fixture.detectChanges();
      expect(regenerate.textContent).toContain('Regenerating');
      http.expectOne('/api/v1/briefs/b1/regenerate').flush({ id: 'j2', status: 'PENDING', attempts: 0, maxAttempts: 3 });
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/briefs/jobs/j2').flush({ id: 'j2', status: 'RUNNING', attempts: 1, maxAttempts: 3 });
      fixture.detectChanges();
      expect(fixture.nativeElement.textContent).toContain('Regenerating · attempt 1/3');
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/briefs/jobs/j2').flush({ id: 'j2', status: 'SUCCEEDED', outcome: 'CREATED', briefId: 'b2' });
      expect(navigate).toHaveBeenCalledWith(['/briefs', 'b2']);
      fixture.detectChanges();

      regenerate.click();
      http.expectOne('/api/v1/briefs/b1/regenerate').flush({ id: 'j3', status: 'PENDING', attempts: 0, maxAttempts: 3 });
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/briefs/jobs/j3').flush({ id: 'j3', status: 'FAILED', errorSummary: null, briefId: 'b1' });
      fixture.detectChanges();
      expect(fixture.nativeElement.textContent).toContain('Regeneration failed.');
      expect(navigate).toHaveBeenCalledTimes(1);

      regenerate.click();
      http.expectOne('/api/v1/briefs/b1/regenerate').flush({ id: 'j4', status: 'PENDING', attempts: 0, maxAttempts: 3 });
      vi.advanceTimersByTime(2000);
      http.expectOne('/api/v1/briefs/jobs/j4').flush({}, { status: 500, statusText: 'Error' });
      fixture.detectChanges();
      expect(fixture.nativeElement.textContent).toContain('read the regeneration status');
      fixture.destroy();
    } finally {
      vi.useRealTimers();
    }
  });
});
