import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { DecisionRevision, TransactionLink } from '../../core/models/journal.model';
import { Transaction } from '../../core/models/portfolio.model';
import { decision, SNAPSHOT } from '../../testing/journal-fixtures';
import { changeRows, DecisionDetail } from './decision-detail';

const HISTORY: DecisionRevision[] = [
  { sequence: 1, kind: 'CREATED', reason: null, statusAfter: 'DRAFT', changes: { title: { from: null, to: 'Mua thêm FPT' } }, createdAt: '2026-10-30T02:00:00Z' },
  { sequence: 2, kind: 'FINALIZED', reason: null, statusAfter: 'DECIDED', changes: { status: { from: 'DRAFT', to: 'DECIDED' } }, createdAt: '2026-10-30T03:00:00Z' },
];

describe('DecisionDetail', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create(detail = decision(), history: DecisionRevision[] = []) {
    const fixture = TestBed.createComponent(DecisionDetail);
    fixture.componentRef.setInput('id', 'd1');
    fixture.detectChanges();
    http.expectOne('/api/v1/decisions/d1').flush(detail);
    http.expectOne('/api/v1/decisions/d1/history').flush(history);
    fixture.detectChanges();
    return fixture;
  }

  it('finalizes a draft with the version it shows and reloads the history', () => {
    const fixture = create();
    expect(fixture.nativeElement.textContent).toContain('The snapshot is stored when the decision is finalized');

    const finalize = [...fixture.nativeElement.querySelectorAll('button')].find((b: HTMLButtonElement) => b.textContent?.includes('Finalize'));
    finalize.click();
    const request = http.expectOne('/api/v1/decisions/d1/finalize');
    expect(request.request.body).toEqual({ expectedVersion: 0, reason: null });
    request.flush(decision({ status: 'DECIDED', version: 1, snapshot: SNAPSHOT, actions: ['AMEND', 'EXECUTE', 'CANCEL'] }));
    http.expectOne('/api/v1/decisions/d1/history').flush(HISTORY);
    fixture.detectChanges();

    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('Decided');
    expect(text).toContain('Held 100 units');
    expect(text).toContain('Missing prices: VNM');
    expect(text).toContain('No price');
    expect(text).toContain('Risk tolerance MODERATE');
    expect(text).toContain('Finalized');
    expect(text).toContain('DRAFT → DECIDED');
  });

  it('requires a reason before cancelling', () => {
    const fixture = create(decision({ status: 'DECIDED', version: 2, snapshot: SNAPSHOT, actions: ['AMEND', 'EXECUTE', 'CANCEL'] }));
    const cancel = [...fixture.nativeElement.querySelectorAll('button')].find((b: HTMLButtonElement) => b.textContent?.includes('Cancel decision'));
    cancel.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Give a reason to cancel');

    const reason: HTMLInputElement = fixture.nativeElement.querySelector('input[name="reason"]');
    reason.value = 'Không còn phù hợp';
    reason.dispatchEvent(new Event('input'));
    cancel.click();
    const request = http.expectOne('/api/v1/decisions/d1/cancel');
    expect(request.request.body).toEqual({ expectedVersion: 2, reason: 'Không còn phù hợp' });
    request.flush(decision({ status: 'CANCELLED', version: 3, actions: [], cancelReason: 'Không còn phù hợp' }));
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Cancelled');
  });

  it('shows unavailable evidence with its copied details and linked transaction states', () => {
    const fixture = create(
      decision({
        status: 'EXECUTED',
        actions: ['AMEND', 'ATTACH_EVIDENCE', 'LINK_TRANSACTION'],
        evidence: [
          {
            id: 'e1', kind: 'DOCUMENT', role: 'SUPPORTING', sourceId: 'doc1', available: false, title: 'fpt-tong-hop.pdf',
            publisher: 'SSI', publishedOn: '2026-10-27', location: null, excerpt: null, note: null, attachedAt: '2026-10-30T02:00:00Z',
            removedAt: null, removedReason: null,
          },
          {
            id: 'e2', kind: 'CITATION', role: 'CONTRADICTING', sourceId: 'c1', available: true, title: 'Báo cáo ngành',
            publisher: 'VND', publishedOn: null, location: 'trang 3', excerpt: 'Đoạn trích nguyên văn', note: null,
            attachedAt: '2026-10-30T02:00:00Z', removedAt: null, removedReason: null,
          },
        ],
        transactions: [
          {
            id: 'l1', transactionId: 't1', portfolioId: 'p1', symbol: 'FPT', transactionType: 'BUY', tradeDate: '2026-10-29', quantity: 20,
            price: 105000, note: null, linkedAt: '2026-10-30T02:00:00Z', removedAt: null, removedReason: null, state: 'DELETED', current: null,
          },
        ],
      }),
    );
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('fpt-tong-hop.pdf');
    expect(text).toContain('Source unavailable');
    expect(fixture.nativeElement.querySelector('a[href="/documents/doc1"]')).toBeNull();
    expect(text).toContain('Đoạn trích nguyên văn');
    expect(text).toContain('Contradicting');
    expect(text).toContain('Transaction deleted');
  });

  it('attaches evidence chosen from the document library', async () => {
    const fixture = create();
    const attach = [...fixture.nativeElement.querySelectorAll('button')].find((b: HTMLButtonElement) => b.textContent?.includes('Attach evidence'));
    attach.click();
    http.expectOne('/api/v1/documents?page=0&size=50&sort=uploadedAt,desc').flush({
      content: [{ id: 'doc1', originalFilename: 'fpt-tong-hop.pdf' }], page: 0, size: 50, totalElements: 1, totalPages: 1,
    });
    fixture.detectChanges();
    await fixture.whenStable();

    const source: HTMLSelectElement = fixture.nativeElement.querySelector('select[name="sourceId"]');
    source.value = source.options[1].value;
    source.dispatchEvent(new Event('change'));
    fixture.nativeElement.querySelector('[data-testid="evidence-form"]').dispatchEvent(new Event('submit'));
    const request = http.expectOne('/api/v1/decisions/d1/evidence');
    expect(request.request.body).toEqual({ kind: 'DOCUMENT', role: 'SUPPORTING', sourceId: 'doc1', note: null, expectedVersion: 0 });
    request.flush(decision({ version: 1 }));
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
  });

  function buttonByText(fixture: { nativeElement: HTMLElement }, text: string): HTMLButtonElement {
    return [...fixture.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
  }

  function choose(fixture: { nativeElement: HTMLElement; detectChanges: () => void }, selector: string, value: string): void {
    const select = fixture.nativeElement.querySelector(selector) as HTMLSelectElement;
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function typeInto(fixture: { nativeElement: HTMLElement }, selector: string, value: string): void {
    const input = fixture.nativeElement.querySelector(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  const LINK: TransactionLink = {
    id: 'l1', transactionId: 't1', portfolioId: 'p1', symbol: 'FPT', transactionType: 'BUY', tradeDate: '2026-10-29', quantity: 20,
    price: 105000, note: null, linkedAt: '2026-10-30T02:00:00Z', removedAt: null, removedReason: null, state: 'CURRENT', current: null,
  };

  function trade(id: string, quantity: number): Transaction {
    return {
      id, portfolioId: 'p1', instrumentId: 'i1', symbol: 'FPT', instrumentName: 'FPT', type: 'BUY', tradeDate: '2026-10-29', quantity,
      price: 105000, fees: 0, taxes: 0, grossAmount: quantity * 105000, notes: null, createdAt: '2026-10-29T02:00:00Z',
    } as Transaction;
  }

  it('shows the load error and an empty history when either request fails', () => {
    const fixture = TestBed.createComponent(DecisionDetail);
    fixture.componentRef.setInput('id', 'd1');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading decision');
    http.expectOne('/api/v1/decisions/d1').flush({ detail: 'Decision not found' }, { status: 404, statusText: 'Not Found' });
    http.expectOne('/api/v1/decisions/d1/history').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="history"]')).toBeNull();
  });

  it('shows a watchlist decision without a symbol, its stored dates and an unheld, unpriced snapshot', () => {
    const fixture = create(
      decision({
        status: 'CANCELLED', decisionType: 'OBSERVE', symbol: null, portfolioId: null, portfolioName: 'Danh mục cũ', actions: [],
        intendedQuantity: null, intendedPrice: 98000, intendedAllocationPct: 12.5, rationale: null,
        finalizedAt: '2026-10-30T03:00:00Z', executedAt: null, cancelledAt: '2026-11-02T03:00:00Z', cancelReason: 'Đổi kế hoạch',
        snapshot: {
          ...SNAPSHOT!,
          portfolio: { ...SNAPSHOT!.portfolio!, totalMarketValue: 14000000 },
          position: { ...SNAPSHOT!.position!, held: false, latestPrice: null, priceAsOf: null, priceSource: null },
          missingPrices: [],
          limitations: [],
          investor: { ...SNAPSHOT!.investor, configured: false, goals: [
            { id: 'g1', name: 'Quỹ hưu trí', priority: 'HIGH', targetAmount: 2000000000, currency: 'VND', targetDate: '2040-01-01' },
            { id: 'g2', name: 'Dự phòng', priority: 'LOW', targetAmount: null, currency: 'VND', targetDate: null },
          ] },
        },
      }),
      [{ sequence: 3, kind: 'CANCELLED', reason: 'Đổi kế hoạch', statusAfter: 'CANCELLED', changes: { status: 'CANCELLED', quantity: null }, createdAt: '2026-11-02T03:00:00Z' }],
    );
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('Whole portfolio');
    expect(text).toContain('Danh mục cũ');
    expect(text).toContain('(deleted)');
    expect(text).toContain('98,000');
    expect(text).toContain('12.5%');
    expect(text).toContain('Đổi kế hoạch');
    expect(text).toContain('Not held at the snapshot');
    expect(text).toContain('No price observation was available');
    expect(text).toContain('market value 14,000,000');
    expect(text).toContain('No investor profile was configured');
    expect(text).toContain('Quỹ hưu trí · HIGH · 2,000,000,000 VND');
    expect(text).toContain('by 2040-01-01');
    expect(text).toContain('Reason: Đổi kế hoạch');
    expect(text).not.toContain('Missing prices');
    expect(fixture.nativeElement.querySelector('input[name="reason"]')).toBeNull();
    expect(fixture.nativeElement.querySelector('a[href="/journal/d1/edit"]')).toBeNull();
  });

  it('marks a decision executed with the reason and reports a conflict without changing it', () => {
    const fixture = create(decision({ status: 'DECIDED', version: 2, actions: ['AMEND', 'EXECUTE', 'CANCEL'], transactions: [LINK] }));
    expect(fixture.nativeElement.querySelector('a[href="/journal/d1/edit"]').textContent).toContain('Amend');
    expect(fixture.nativeElement.textContent).toContain('executed only through at least one linked portfolio transaction');

    typeInto(fixture, 'input[name="reason"]', 'Đã khớp lệnh');
    buttonByText(fixture, 'Mark executed').click();
    const failed = http.expectOne('/api/v1/decisions/d1/execute');
    expect(failed.request.body).toEqual({ expectedVersion: 2, reason: 'Đã khớp lệnh' });
    failed.flush({ code: 'DECISION_CONFLICT' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(buttonByText(fixture, 'Mark executed').disabled).toBe(false);

    buttonByText(fixture, 'Mark executed').click();
    http.expectOne('/api/v1/decisions/d1/execute').flush(
      decision({ status: 'EXECUTED', version: 3, actions: ['AMEND'], executedAt: '2026-11-01T02:00:00Z', transactions: [LINK] }),
    );
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Executed');
    expect(fixture.nativeElement.textContent).toContain('Current');
    expect(fixture.nativeElement.querySelector('.alert--error')).toBeNull();
  });

  it('loads the sources that match each evidence kind', async () => {
    const fixture = create();
    buttonByText(fixture, 'Attach evidence').click();
    http.expectOne((r) => r.url === '/api/v1/documents').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('input[name="sourceId"]')).not.toBeNull();

    choose(fixture, 'select[name="kind"]', 'EMAIL');
    const emails = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(emails.request.params.get('size')).toBe('50');
    emails.flush({ content: [{ id: 'm1', subject: null, senderName: 'SSI Research' }], page: 0, size: 50, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('select[name="sourceId"]').textContent).toContain('(no subject) · SSI Research');

    choose(fixture, 'select[name="kind"]', 'RESEARCH_ITEM');
    http.expectOne((r) => r.url === '/api/v1/emails').flush({
      content: [{ id: 'm2', subject: 'Cập nhật FPT', senderName: null }], page: 0, size: 50, totalElements: 1, totalPages: 1,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    choose(fixture, 'select[name="emailId"]', 'm2');
    http.expectOne('/api/v1/emails/m2/research-items').flush([
      { id: 'r1', itemType: 'RATING', ticker: 'FPT', title: null },
      { id: 'r2', itemType: 'NEWS', ticker: null, title: 'Tin ngành' },
    ]);
    fixture.detectChanges();
    const options = [...fixture.nativeElement.querySelectorAll('select[name="sourceId"] option')].map((o) => (o as HTMLOptionElement).textContent?.trim());
    expect(options).toEqual(['Choose…', 'RATING · FPT', 'Tin ngành']);

    choose(fixture, 'select[name="emailId"]', '');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('select[name="sourceId"]')).toBeNull();

    choose(fixture, 'select[name="kind"]', 'IMPACT_ASSESSMENT');
    http.expectOne('/api/v1/intelligence/portfolios/p1/impact-assessments').flush([{ id: 'a1', createdAt: '2026-10-29T02:00:00Z' }]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('select[name="sourceId"]').textContent).toContain('Assessment of');

    choose(fixture, 'select[name="kind"]', 'CITATION');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('chunk id of a stored citation');

    buttonByText(fixture, 'Close').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="evidence-form"]')).toBeNull();
  });

  it('asks for a source before attaching a typed citation id with a note', async () => {
    const fixture = create();
    buttonByText(fixture, 'Attach evidence').click();
    http.expectOne((r) => r.url === '/api/v1/documents').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    await fixture.whenStable();
    choose(fixture, 'select[name="kind"]', 'CITATION');
    choose(fixture, 'select[name="role"]', 'BACKGROUND');

    const form = fixture.nativeElement.querySelector('[data-testid="evidence-form"]');
    form.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Choose a source or enter its id');

    typeInto(fixture, 'input[name="sourceId"]', ' chunk-7 ');
    typeInto(fixture, 'input[name="note"]', ' Số liệu doanh thu ');
    form.dispatchEvent(new Event('submit'));
    const request = http.expectOne('/api/v1/decisions/d1/evidence');
    expect(request.request.body).toEqual({ kind: 'CITATION', role: 'BACKGROUND', sourceId: 'chunk-7', note: 'Số liệu doanh thu', expectedVersion: 0 });
    request.flush(decision({ version: 1 }));
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="evidence-form"]')).toBeNull();
  });

  it('removes evidence only with a reason and lists removed evidence', () => {
    const evidence = {
      id: 'e1', kind: 'EMAIL' as const, role: 'SUPPORTING' as const, sourceId: 'm1', available: true, title: null, publisher: 'SSI',
      publishedOn: '2026-10-27', location: 'đoạn 2', excerpt: null, note: 'Ý chính', attachedAt: '2026-10-30T02:00:00Z', removedAt: null,
      removedReason: null,
    };
    const fixture = create(decision({ evidence: [evidence] }));
    expect(fixture.nativeElement.querySelector('a[href="/emails/m1"]')).not.toBeNull();
    expect(fixture.nativeElement.textContent).toContain('Ý chính');

    const prompt = vi.spyOn(window, 'prompt').mockReturnValue('   ');
    buttonByText(fixture, 'Remove').click();
    http.expectNone((r) => r.url.startsWith('/api/v1/decisions/d1/evidence'));

    prompt.mockReturnValue(' Nguồn sai ');
    buttonByText(fixture, 'Remove').click();
    const request = http.expectOne((r) => r.url === '/api/v1/decisions/d1/evidence/e1');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.params.get('reason')).toBe('Nguồn sai');
    expect(request.request.params.get('expectedVersion')).toBe('0');
    request.flush(decision({ version: 1, evidence: [{ ...evidence, removedAt: '2026-10-31T02:00:00Z', removedReason: 'Nguồn sai' }] }));
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No evidence attached');
    expect(fixture.nativeElement.textContent).toContain('Removed evidence (1)');
    expect(fixture.nativeElement.textContent).toContain('Nguồn sai');
    prompt.mockRestore();
  });

  it('links only transactions that are not linked yet and unlinks with a reason', async () => {
    const fixture = create(decision({ transactions: [LINK, { ...LINK, id: 'l2', transactionId: 't9', state: 'CHANGED' }] }));
    expect(fixture.nativeElement.textContent).toContain('Changed since linked');

    buttonByText(fixture, 'Link transaction').click();
    http.expectOne((r) => r.url === '/api/v1/portfolios/p1/transactions').flush({
      content: [trade('t1', 20), trade('t2', 30)], page: 0, size: 100, totalElements: 2, totalPages: 1,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    const options = [...fixture.nativeElement.querySelectorAll('select[name="transactionId"] option')].map((o) => (o as HTMLOptionElement).value);
    expect(options).toEqual(['', 't2']);

    const form = fixture.nativeElement.querySelector('[data-testid="link-form"]');
    form.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Choose a transaction to link');

    choose(fixture, 'select[name="transactionId"]', 't2');
    typeInto(fixture, 'input[name="linkNote"]', 'Lệnh mua đợt 2');
    form.dispatchEvent(new Event('submit'));
    const link = http.expectOne('/api/v1/decisions/d1/transactions');
    expect(link.request.body).toEqual({ transactionId: 't2', expectedVersion: 0, note: 'Lệnh mua đợt 2' });
    link.flush(decision({ version: 1, transactions: [{ ...LINK, removedAt: '2026-10-31T02:00:00Z', removedReason: 'Nhầm lệnh' }, { ...LINK, id: 'l3', transactionId: 't2' }] }));
    http.expectOne('/api/v1/decisions/d1/history').flush([]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="link-form"]')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('Unlinked: Nhầm lệnh');
    expect(fixture.nativeElement.querySelectorAll('[data-link] button').length).toBe(1);

    const prompt = vi.spyOn(window, 'prompt').mockReturnValue(null);
    buttonByText(fixture, 'Unlink').click();
    http.expectNone((r) => r.url.startsWith('/api/v1/decisions/d1/transactions/'));
    prompt.mockReturnValue('Không liên quan');
    buttonByText(fixture, 'Unlink').click();
    const unlink = http.expectOne((r) => r.url === '/api/v1/decisions/d1/transactions/l3');
    expect(unlink.request.params.get('reason')).toBe('Không liên quan');
    unlink.flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('could not be saved');
    prompt.mockRestore();
  });

  it('reports a failure to load the portfolio transactions', () => {
    const fixture = create();
    buttonByText(fixture, 'Link transaction').click();
    http.expectOne((r) => r.url === '/api/v1/portfolios/p1/transactions').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    buttonByText(fixture, 'Close').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="link-form"]')).toBeNull();
  });

  it('formats revision changes', () => {
    expect(changeRows({ title: { from: 'A', to: 'B' }, kind: 'DOCUMENT', quantity: 5 })).toEqual([
      { field: 'title', from: 'A', to: 'B' },
      { field: 'kind', value: 'DOCUMENT' },
      { field: 'quantity', value: '5' },
    ]);
    expect(changeRows({ note: { to: '' }, tags: ['FPT'] })).toEqual([
      { field: 'note', from: '—', to: '—' },
      { field: 'tags', value: '["FPT"]' },
    ]);
  });
});
