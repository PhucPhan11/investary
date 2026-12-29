import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { PortfolioAnswer } from '../../core/models/intelligence.model';
import { AssistantAnswer, KnowledgeStatus } from '../../core/models/knowledge.model';
import { Portfolio } from '../../core/models/portfolio.model';
import { ResearchAssistant } from './research-assistant';

const status: KnowledgeStatus = {
  embedding: { available: true, provider: 'ollama', model: 'bge-m3', dimensions: 1024 },
  chat: { available: false, provider: null, model: 'none:qwen3:8b', dimensions: null },
  indexVersion: 'v1',
  autoIndex: true,
  workerEnabled: true,
  sources: { PENDING: 1, PROCESSING: 0, INDEXED: 3, FAILED: 0, SKIPPED: 1 },
  staleSources: 0,
  untrackedSources: 0,
  searchableSources: 3,
  searchableChunks: 12,
};

const answer: AssistantAnswer = {
  answer: 'Theo TCBS, SCS đang ở trạng thái Chờ mua [S1].',
  evidenceStatus: 'PARTIAL',
  citations: [
    {
      label: 'S1',
      sourceType: 'EMAIL',
      sourceId: 'e1',
      title: 'Cơ hội đầu tư | 28/10/2026',
      publisher: 'TCBS',
      publishedAt: '2026-10-28',
      dateBasis: 'EMAIL_SENT',
      pageStart: null,
      pageEnd: null,
      section: '3. Khuyến nghị cổ phiếu',
      location: '3. Khuyến nghị cổ phiếu',
      senderName: 'Research Desk',
      senderAddress: 'research@example.com',
      sentAt: '2026-10-28T12:14:40Z',
      chunkId: 'c1',
      excerpt: 'SCS - Chờ mua - Trong quý 3/2026...',
    },
  ],
  retrievedSourceIds: ['e1'],
  coverageGaps: ['SSI'],
  warnings: ['Không tìm thấy tài liệu đã lập chỉ mục từ: SSI.'],
  newestEvidenceDate: '2026-10-28',
  model: 'ollama:qwen3:8b',
  disclaimer: 'Không phải lời khuyên đầu tư.',
};

describe('ResearchAssistant', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ResearchAssistant],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function render(portfolios: Portfolio[] = []) {
    const fixture = TestBed.createComponent(ResearchAssistant);
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/status').flush(status);
    http.expectOne('/api/v1/portfolios').flush(portfolios);
    fixture.detectChanges();
    return fixture;
  }

  function portfolio(id: string, name: string): Portfolio {
    return { id, name, description: null, baseCurrency: 'VND', transactionCount: 1, createdAt: '', updatedAt: '' };
  }

  function switchToPortfolioMode(el: HTMLElement): void {
    const radio = el.querySelector<HTMLInputElement>('input[value="PORTFOLIO"]')!;
    radio.checked = true;
    radio.dispatchEvent(new Event('change'));
  }

  it('offers the known brokerages in the filter', () => {
    const el = render().nativeElement as HTMLElement;

    const options = [...el.querySelectorAll<HTMLOptionElement>('#brokerage-options option')].map((option) => option.value);
    expect(options).toEqual(['TCBS', 'SSI', 'VNDIRECT', 'VCBS', 'MBS']);
  });

  it('never picks a portfolio when there are several', async () => {
    const fixture = render([portfolio('p1', 'Dài hạn'), portfolio('p2', 'Lướt sóng')]);
    const el = fixture.nativeElement as HTMLElement;

    switchToPortfolioMode(el);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(el.querySelector('[data-testid="choose-portfolio"]')).not.toBeNull();
    expect(el.querySelectorAll('select[name="portfolioId"] option').length).toBe(3);
    const textarea = el.querySelector<HTMLTextAreaElement>('textarea[name="question"]')!;
    textarea.value = 'Danh mục của tôi có rủi ro gì?';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    expect(el.querySelector('.assistant__filters')).toBeNull();
  });

  it('asks a portfolio-aware question and shows the portfolio facts apart from the cited answer', async () => {
    const fixture = render([portfolio('p1', 'Dài hạn')]);
    const el = fixture.nativeElement as HTMLElement;

    switchToPortfolioMode(el);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('[data-testid="choose-portfolio"]')).toBeNull();

    const textarea = el.querySelector<HTMLTextAreaElement>('textarea[name="question"]')!;
    textarea.value = 'SCS ảnh hưởng thế nào?';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();

    const request = http.expectOne('/api/v1/intelligence/ask');
    expect(request.request.body).toEqual({ question: 'SCS ảnh hưởng thế nào?', portfolioId: 'p1' });
    const reply: PortfolioAnswer = {
      portfolioId: 'p1',
      portfolioName: 'Dài hạn',
      portfolioSummary: {} as PortfolioAnswer['portfolioSummary'],
      holdings: [],
      portfolioFacts: 'Danh mục: Dài hạn (tiền tệ VND)\n- SCS: số lượng 1000',
      profileConfigured: false,
      goalCount: 0,
      focusSymbols: ['SCS'],
      answer: answer.answer,
      evidenceStatus: 'SUPPORTED',
      citations: answer.citations,
      retrievedSourceIds: ['e1'],
      warnings: [],
      newestEvidenceDate: '2026-10-28',
      model: 'ollama:qwen3:8b',
      disclaimer: 'Không phải lời khuyên đầu tư.',
    };
    request.flush(reply);
    fixture.detectChanges();

    expect(el.textContent).toContain('Portfolio: Dài hạn');
    expect(el.querySelector('.portfolio-facts__text')!.textContent).toContain('SCS: số lượng 1000');
    expect(el.querySelector('.turn__text')!.textContent).toContain('Theo TCBS');
    expect(el.textContent).toContain('Supported by sources');
  });

  it('reports a missing AI provider and knowledge base counts', () => {
    const el = render().nativeElement as HTMLElement;

    expect(el.textContent).toContain('The AI provider is not configured');
    expect(el.textContent).toContain('3 searchable sources');
    expect(el.textContent).toContain('1 waiting to be indexed');
  });

  it('asks a question and shows the answer with linked citations, gaps and warnings', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.link-button')!.click();
    const request = http.expectOne('/api/v1/research/ask');
    expect(request.request.body).toEqual({ question: 'What is TCBS recommending for SCS shares?' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Searching sources');

    request.flush(answer);
    fixture.detectChanges();

    expect(el.querySelector('.turn__text')!.textContent).toContain('Theo TCBS, SCS đang ở trạng thái Chờ mua');
    expect(el.querySelector('button.cite')!.textContent!.trim()).toBe('S1');
    expect(el.textContent).toContain('Partially supported');
    expect(el.textContent).toContain('No indexed evidence from: SSI.');
    expect(el.querySelector('.source__title')!.getAttribute('href')).toBe('/emails/e1');
    expect(el.querySelector('.source__meta')!.textContent).toContain('Email date');
    expect(el.querySelector('.source__excerpt')!.textContent).toContain('SCS - Chờ mua');

    el.querySelector<HTMLButtonElement>('button.cite')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.source--active')).not.toBeNull();
  });

  it('shows provider errors on the question that failed', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;

    el.querySelector<HTMLButtonElement>('.link-button')!.click();
    http.expectOne('/api/v1/research/ask').flush(
      { code: 'AI_NOT_CONFIGURED', detail: 'No chat model is configured.' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();

    expect(el.querySelector('.turn [role="alert"]')!.textContent).toContain('No chat model is configured.');
  });
  function renderWith(s: KnowledgeStatus | null, portfolios: Portfolio[] | null) {
    const fixture = TestBed.createComponent(ResearchAssistant);
    fixture.detectChanges();
    const statusRequest = http.expectOne('/api/v1/knowledge/status');
    if (s) statusRequest.flush(s);
    else statusRequest.flush({}, { status: 500, statusText: 'Error' });
    const portfolioRequest = http.expectOne('/api/v1/portfolios');
    if (portfolios) portfolioRequest.flush(portfolios);
    else portfolioRequest.flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  async function setField(fixture: { nativeElement: HTMLElement; detectChanges(): void; whenStable(): Promise<unknown> }, name: string, value: string) {
    await fixture.whenStable();
    const input = fixture.nativeElement.querySelector(`[name="${name}"]`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event(input.tagName === 'SELECT' ? 'change' : 'input'));
    fixture.detectChanges();
  }

  it('summarises every knowledge base state and which provider is missing', () => {
    const { el } = renderWith(
      { ...status, embedding: { ...status.embedding, available: false }, sources: { PENDING: 0, PROCESSING: 0, INDEXED: 1, FAILED: 2, SKIPPED: 3 }, staleSources: 4, untrackedSources: 5, searchableSources: 1 },
      [],
    );
    const text = el.textContent ?? '';
    expect(text).toContain('not configured (embeddings and chat)');
    expect(text).toContain('1 searchable source (');
    expect(text).toContain('2 failed');
    expect(text).toContain('3 skipped');
    expect(text).toContain('4 need reindexing');
    expect(text).toContain('5 not tracked yet');
    expect(text).not.toContain('waiting to be indexed');
  });

  it('names only the missing provider and hides the notice when both are configured', () => {
    expect(renderWith({ ...status, embedding: { ...status.embedding, available: false }, chat: { ...status.chat, available: true } }, []).el.textContent)
      .toContain('not configured (embeddings).');
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [ResearchAssistant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    expect(renderWith({ ...status, chat: { ...status.chat, available: true } }, []).el.textContent).not.toContain('not configured');
  });

  it('shows status and portfolio load errors, and asks for a portfolio when none exists', async () => {
    const { fixture, el } = renderWith(null, null);
    expect(el.querySelector('.alert--error')?.textContent).toContain('knowledge base status');
    switchToPortfolioMode(el);
    fixture.detectChanges();
    expect(el.textContent).toContain('Could not load portfolios');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [ResearchAssistant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const empty = renderWith(status, []);
    switchToPortfolioMode(empty.el);
    empty.fixture.detectChanges();
    expect(empty.el.querySelector('a[href="/portfolios"]')).not.toBeNull();
  });

  it('sends the chosen filters, describes them on the turn and clears them', async () => {
    const { fixture, el } = renderWith(status, []);
    await setField(fixture, 'question', 'ab');
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);

    await setField(fixture, 'question', 'Rủi ro của SCS?');
    await setField(fixture, 'ticker', 'SCS');
    await setField(fixture, 'brokerage', 'TCBS');
    await setField(fixture, 'sourceType', 'NOTE');
    await setField(fixture, 'from', '2026-01-01');
    await setField(fixture, 'to', '2026-10-31');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.textContent).toContain('Asking');
    const request = http.expectOne('/api/v1/research/ask');
    expect(request.request.body).toEqual({ question: 'Rủi ro của SCS?', ticker: 'SCS', brokerage: 'TCBS', sourceType: 'NOTE', from: '2026-01-01', to: '2026-10-31' });
    expect(el.querySelector('.turn__question')!.textContent).toContain('ticker SCS · TCBS · your notes · from 2026-01-01 · to 2026-10-31');
    request.flush({ ...answer, citations: [], coverageGaps: [], warnings: [], newestEvidenceDate: null });
    fixture.detectChanges();
    expect(el.textContent).toContain('This answer cites no sources');
    expect(el.textContent).not.toContain('Newest evidence');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Clear filters')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect((el.querySelector('[name="ticker"]') as HTMLInputElement).value).toBe('');

    for (const [type, text] of [['DOCUMENT', 'PDF reports'], ['EMAIL', 'emails']]) {
      await setField(fixture, 'sourceType', type);
      await setField(fixture, 'question', `Câu hỏi ${type}`);
      (el.querySelector('textarea') as HTMLTextAreaElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true }));
      http.expectOne('/api/v1/research/ask').flush(answer);
      fixture.detectChanges();
      expect([...el.querySelectorAll('.turn__question')].at(-1)!.textContent).toContain(text);
    }
  });

  it('shows the date basis of PDF and note citations and switches the source panel between turns', async () => {
    const { fixture, el } = renderWith(status, []);
    const pdf = { ...answer.citations[0], label: 'S1', sourceType: 'DOCUMENT' as const, sourceId: 'd1', dateBasis: 'PUBLISHED', location: 'trang 3' };
    const note = { ...answer.citations[0], label: 'S2', sourceType: 'NOTE' as const, sourceId: 'n1', dateBasis: 'NOTE_ENTRY', location: null, publisher: null };
    const links = () => [...el.querySelectorAll('.link-button')] as HTMLButtonElement[];
    links()[0].click();
    http.expectOne('/api/v1/research/ask').flush({ ...answer, answer: 'Một [S1] hai [S2].', citations: [pdf, note] });
    fixture.detectChanges();
    const meta = [...el.querySelectorAll('.source__meta')].map((m) => m.textContent ?? '');
    expect(meta[0]).toContain('Published');
    expect(meta[0]).toContain('trang 3');
    expect(meta[1]).toContain('Note entry');
    expect(el.querySelector('.source__title[href="/notes/n1"]')).not.toBeNull();

    await setField(fixture, 'question', 'Câu hỏi thứ hai');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/research/ask').flush(answer);
    fixture.detectChanges();
    expect(el.querySelectorAll('.source').length).toBe(1);

    (el.querySelectorAll('.turn')[0].querySelector('button.cite') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelectorAll('.source').length).toBe(2);
    expect(el.querySelector('.turn--selected .turn__question')!.textContent).toContain('What is TCBS recommending');
  });

  it('labels a portfolio answer with the chosen portfolio name when the backend omits it and reports errors', async () => {
    const { fixture, el } = renderWith(status, [portfolio('p1', 'Dài hạn'), portfolio('p2', 'Lướt sóng')]);
    switchToPortfolioMode(el);
    fixture.detectChanges();
    await setField(fixture, 'portfolioId', 'p2');
    await setField(fixture, 'question', 'Danh mục có rủi ro gì?');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const failed = http.expectOne('/api/v1/intelligence/ask');
    expect(failed.request.body.portfolioId).toBe('p2');
    failed.flush({ detail: 'Portfolio not found' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el.querySelector('.turn [role="alert"]')).not.toBeNull();

    await setField(fixture, 'question', 'Lần nữa?');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/intelligence/ask').flush({
      portfolioId: 'p2', portfolioName: '', portfolioFacts: 'Danh mục: Lướt sóng', focusSymbols: [], answer: 'Không đủ dữ liệu.', evidenceStatus: 'INSUFFICIENT',
      citations: [], retrievedSourceIds: [], warnings: [], newestEvidenceDate: null, model: null, disclaimer: 'Không phải lời khuyên.',
    });
    fixture.detectChanges();
    expect(el.textContent).toContain('Portfolio: Lướt sóng');
    expect(el.textContent).toContain('Insufficient evidence');
  });
});
