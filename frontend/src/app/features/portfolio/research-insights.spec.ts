import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Assessment, EvidenceReference, RelevantResearch } from '../../core/models/intelligence.model';
import { ResearchInsights } from './research-insights';

const LIST_URL = '/api/v1/intelligence/portfolios/p1/impact-assessments';

function evidence(overrides: Partial<EvidenceReference> = {}): EvidenceReference {
  return {
    label: null, matchKind: 'DIRECT', sourceType: 'DOCUMENT', sourceId: 'doc1', title: 'FPT cập nhật', publisher: 'SSI',
    publishedAt: '2026-10-20', dateBasis: 'PUBLISHED', location: 'trang 2', excerpt: 'Doanh thu tăng', chunkId: 'c1',
    contentSha256: null, outdated: false, ...overrides,
  };
}

const RESEARCH: RelevantResearch = {
  portfolioId: 'p1', today: '2026-10-30', freshDays: 30, searchMode: 'LEXICAL_ONLY', disclaimer: 'Not advice',
  holdings: [
    {
      instrumentId: 'i1', symbol: 'FPT', name: 'FPT', newestEvidenceDate: '2026-10-20',
      direct: [evidence()],
      mentions: [evidence({ chunkId: 'c2', matchKind: 'MENTION', sourceType: 'EMAIL', sourceId: 'm1', title: 'Bản tin', dateBasis: 'EMAIL_SENT', location: null, outdated: true })],
    },
    { instrumentId: 'i2', symbol: 'VNM', name: 'VNM', newestEvidenceDate: null, direct: [], mentions: [] },
  ],
  marketContext: [evidence({ chunkId: 'c3', matchKind: 'MARKET_CONTEXT', title: 'Vĩ mô tháng 10', publishedAt: null })],
};

function assessment(overrides: Partial<Assessment> = {}): Assessment {
  return {
    id: 'a1', portfolioId: 'p1', createdAt: '2026-10-30T02:00:00Z', aiStatus: 'COMPLETED', model: 'm', overallSummary: 'Tổng quan có trích dẫn',
    overallEvidenceStatus: 'SUPPORTED', warnings: ['One citation was removed'], stale: true, staleReasons: ['HOLDINGS_CHANGED', 'EVIDENCE_CHANGED'],
    snapshot: { portfolioName: 'P', currency: 'VND', valuationDate: '2026-10-30', totalCostBasis: '1' },
    items: [
      {
        instrumentId: 'i1', symbol: 'FPT', deterministicCategory: 'DIRECT_HOLDING', category: 'POTENTIAL_OPPORTUNITY', summary: 'Tăng trưởng [S1]',
        aiInterpretation: true, evidenceStatus: 'PARTIAL', evidence: [evidence({ label: 'S1' })],
      },
      {
        instrumentId: 'i2', symbol: 'VNM', deterministicCategory: 'INSUFFICIENT_EVIDENCE', category: 'INSUFFICIENT_EVIDENCE', summary: null,
        aiInterpretation: false, evidenceStatus: 'SUPPORTED', evidence: [],
      },
    ],
    disclaimer: 'Not a trading signal.',
    ...overrides,
  } as Assessment;
}

describe('ResearchInsights', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create(list: object[] = []) {
    const fixture = TestBed.createComponent(ResearchInsights);
    fixture.componentRef.setInput('portfolioId', 'p1');
    fixture.detectChanges();
    http.expectOne(LIST_URL).flush(list);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return [...el.querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(text)) as HTMLButtonElement;
  }

  it('matches research per holding and links evidence to its stored source', () => {
    const { fixture, el } = create();
    expect(el.textContent).toContain('No saved assessments yet');

    button(el, 'Find relevant research').click();
    fixture.detectChanges();
    expect(button(el, 'Matching').disabled).toBe(true);
    expect(button(el, 'Run impact assessment').disabled).toBe(true);
    http.expectOne({ method: 'POST', url: '/api/v1/intelligence/portfolios/p1/relevant-research' }).flush(RESEARCH);
    fixture.detectChanges();

    expect(el.textContent).toContain('No embedding model configured');
    expect(el.textContent).toContain('1 direct · 1 mentions');
    expect(el.textContent).toContain('No research in the library mentions VNM');
    expect(el.textContent).toContain('Older than 30 days');
    expect(el.textContent).toContain('email Oct');
    expect(el.textContent).toContain('Vĩ mô tháng 10');
    expect(el.querySelector('a[href="/documents/doc1"]')).not.toBeNull();
    expect(el.querySelector('a[href="/emails/m1"]')).not.toBeNull();
  });

  it('reports matching, assessment and list failures', () => {
    const { fixture, el } = create();
    button(el, 'Find relevant research').click();
    http.expectOne('/api/v1/intelligence/portfolios/p1/relevant-research').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('match research');

    button(el, 'Run impact assessment').click();
    http.expectOne({ method: 'POST', url: LIST_URL }).flush({}, { status: 429, statusText: 'Too Many Requests' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(button(el, 'Run impact assessment').disabled).toBe(false);

    fixture.componentRef.setInput('revision', 1);
    fixture.detectChanges();
    http.expectOne(LIST_URL).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('saved assessments');
  });

  it('runs an assessment and shows AI interpretation separately from the deterministic category', () => {
    const { fixture, el } = create();
    button(el, 'Run impact assessment').click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Assessing');
    http.expectOne({ method: 'POST', url: LIST_URL }).flush(assessment());
    http.expectOne({ method: 'GET', url: LIST_URL }).flush([
      { id: 'a1', createdAt: '2026-10-30T02:00:00Z', aiStatus: 'COMPLETED', itemCount: 2, stale: true, staleReasons: ['HOLDINGS_CHANGED', 'EVIDENCE_CHANGED'] },
    ]);
    fixture.detectChanges();

    const text = el.textContent ?? '';
    expect(text).toContain('2 holdings · with AI interpretation');
    expect(text).toContain('Stale: holdings changed, evidence changed');
    expect(text).toContain('AI interpretation Tổng quan có trích dẫn');
    expect(text).toContain('Potential opportunity');
    expect(text).toContain('(matching: Direct research)');
    expect(text).toContain('Partially supported');
    expect(text).toContain('One citation was removed');
    expect(text).toContain('Not a trading signal.');
    const rows = el.querySelectorAll('.assessment tbody tr');
    expect(rows[1].textContent).not.toContain('matching:');
    expect(rows[1].textContent).toContain('—');
    expect(el.querySelector('.assessment a.evidence-link')?.getAttribute('title')).toBe('Doanh thu tăng');
  });

  it('opens a saved matching-only assessment and reports a failed open', () => {
    const { fixture, el } = create([
      { id: 'a2', createdAt: '2026-10-29T02:00:00Z', aiStatus: 'NOT_CONFIGURED', itemCount: 1, stale: false, staleReasons: [] },
    ]);
    expect(el.textContent).toContain('1 holdings · matching only');
    const open = el.querySelector('.assessment-list button') as HTMLButtonElement;

    open.click();
    http.expectOne('/api/v1/intelligence/impact-assessments/a2').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('load the assessment');

    open.click();
    http.expectOne('/api/v1/intelligence/impact-assessments/a2').flush(
      assessment({ id: 'a2', aiStatus: 'NOT_CONFIGURED', overallSummary: null, stale: false, staleReasons: [], warnings: [] }),
    );
    fixture.detectChanges();
    expect(el.textContent).toContain('No AI model is configured');
    expect(el.querySelector('.assessment__overall')).toBeNull();
    expect(el.querySelector('.assessment .turn__warnings')).toBeNull();
  });
});
