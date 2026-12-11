import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Note } from '../../core/models/notebook.model';
import { ANSWER, CONSENSUS_NOTE, NOTEBOOK, QUESTION } from '../../testing/notebook-fixtures';
import { NotebookDetailPage } from './notebook-detail';

describe('NotebookDetailPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function create(messages = [QUESTION, ANSWER], notes = [CONSENSUS_NOTE]) {
    const fixture = TestBed.createComponent(NotebookDetailPage);
    fixture.componentRef.setInput('id', 'nb1');
    fixture.detectChanges();
    http.expectOne('/api/v1/notebooks/nb1').flush(NOTEBOOK);
    http.expectOne('/api/v1/notebooks/nb1/messages').flush(messages);
    http.expectOne('/api/v1/notebooks/nb1/notes').flush(notes);
    fixture.detectChanges();
    return fixture;
  }

  function button(fixture: { nativeElement: HTMLElement }, text: string): HTMLButtonElement {
    return [...fixture.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(text)) as HTMLButtonElement;
  }

  it('shows sources with their index state and the saved conversation with citation buttons', () => {
    const fixture = create();
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('1 of 2 searchable');
    expect(text).toContain('Not indexed');
    expect(text).toContain('TCBS khuyến nghị gì?');
    expect(text).toContain('Supported by sources');
    const cite: HTMLButtonElement = fixture.nativeElement.querySelector('button.cite');
    expect(cite.textContent).toBe('S1');
    // The answer is rendered as text, never as HTML.
    expect(fixture.nativeElement.querySelector('.turn__text').innerHTML).not.toContain('[S1]');
    cite.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('#cite-a1-S1').classList).toContain('source--active');
  });

  it('asks a question and appends both messages', async () => {
    const fixture = create([], []);
    await fixture.whenStable();
    const textarea: HTMLTextAreaElement = fixture.nativeElement.querySelector('textarea[name="question"]');
    textarea.value = 'TCBS khuyến nghị gì?';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    fixture.nativeElement.querySelector('form.nb-ask').dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Searching sources and writing an answer');

    const request = http.expectOne('/api/v1/notebooks/nb1/ask');
    expect(request.request.body).toEqual({ question: 'TCBS khuyến nghị gì?' });
    request.flush({ question: QUESTION, answer: ANSWER, coverageGaps: [], disclaimer: 'x' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('.nb-question').length).toBe(1);
    expect(fixture.nativeElement.textContent).toContain('Theo TCBS, khuyến nghị Mua');
  });

  it('renders a consensus note with stored ratings, limitations and deleted sources', () => {
    const fixture = create();
    button(fixture, 'Notes').click();
    fixture.detectChanges();
    const note: HTMLElement = fixture.nativeElement.querySelector('[data-note="n1"]');
    const text = note.textContent ?? '';
    expect(text).toContain('Consensus and disagreement');
    expect(text).toContain('SCS');
    expect(text).toContain('Bán');
    expect(text).toContain('Where sources differ');
    expect(text).toContain('Limitations (1)');
    expect(text).toContain('Source deleted');
    expect(text).toContain('not Investary recommendations');
  });

  it('requests a note for the chosen ticker and polls until it is done', async () => {
    const fixture = create([], []);
    button(fixture, 'Notes').click();
    fixture.detectChanges();
    await fixture.whenStable();
    vi.useFakeTimers();
    const select: HTMLSelectElement = fixture.nativeElement.querySelector('select[data-ticker-for="TIMELINE"]');
    select.value = 'SCS';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const generate = [...fixture.nativeElement.querySelectorAll('.nb-card')][2].querySelector('button') as HTMLButtonElement;
    expect(generate.disabled).toBe(false);
    generate.click();

    const request = http.expectOne('/api/v1/notebooks/nb1/notes');
    expect(request.request.body).toEqual({ kind: 'TIMELINE', ticker: 'SCS' });
    request.flush({ ...CONSENSUS_NOTE, id: 'n2', kind: 'TIMELINE', status: 'PENDING', content: null, citations: [], limitations: [] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Waiting to be generated');

    vi.advanceTimersByTime(3000);
    http.expectOne('/api/v1/notebooks/nb1/notes').flush([{ ...CONSENSUS_NOTE, id: 'n2', kind: 'TIMELINE' }]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Timeline of views');
    vi.advanceTimersByTime(3000);
    http.expectNone('/api/v1/notebooks/nb1/notes');
  });

  it('adds picked documents and personal notes', () => {
    const fixture = create([], []);
    button(fixture, 'Add sources').click();
    http.expectOne('/api/v1/documents?page=0&size=50&sort=uploadedAt,desc').flush({
      content: [
        { id: 'd1', originalFilename: 'TCBS.pdf', brokerageCompany: 'TCBS', ticker: 'SCS', publishedOn: null },
        { id: 'd2', originalFilename: 'VND.pdf', brokerageCompany: 'VNDIRECT', ticker: 'FPT', publishedOn: null },
      ],
      page: 0,
      size: 50,
      totalElements: 2,
      totalPages: 1,
    });
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    http.expectOne((r) => r.url === '/api/v1/notes').flush({
      content: [
        { id: 'n1', kind: 'TICKER', title: 'QQX: Công ty Giả lập', ticker: 'QQX', noteDate: '2026-11-05', entryCount: 2, importedAt: '2026-12-01T00:00:00Z', updatedAt: '2026-12-01T00:00:00Z' },
      ],
      page: 0,
      size: 50,
      totalElements: 1,
      totalPages: 1,
    });
    fixture.detectChanges();

    const boxes: HTMLInputElement[] = [...fixture.nativeElement.querySelectorAll('.picker__list input[type="checkbox"]')];
    expect(boxes[0].disabled).toBe(true); // already in the notebook
    boxes[1].click();
    fixture.detectChanges();
    button(fixture, 'Your notes').click();
    fixture.detectChanges();
    const notes: HTMLInputElement[] = [...fixture.nativeElement.querySelectorAll('.picker__list input[type="checkbox"]')];
    expect(fixture.nativeElement.querySelector('.picker__list').textContent).toContain('QQX: Công ty Giả lập');
    notes[0].click();
    fixture.detectChanges();
    button(fixture, 'Add 2 selected').click();

    const request = http.expectOne('/api/v1/notebooks/nb1/sources');
    expect(request.request.body).toEqual({ documentIds: ['d2'], noteIds: ['n1'] });
    request.flush(NOTEBOOK);
  });
  function type(fixture: { nativeElement: HTMLElement; detectChanges: () => void }, selector: string, value: string): void {
    const input = fixture.nativeElement.querySelector(selector) as HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement;
    input.value = value;
    input.dispatchEvent(new Event(input instanceof HTMLSelectElement ? 'change' : 'input'));
    fixture.detectChanges();
  }

  function submit(fixture: { nativeElement: HTMLElement; detectChanges: () => void }, selector: string): void {
    (fixture.nativeElement.querySelector(selector) as HTMLElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  function errorText(fixture: { nativeElement: HTMLElement }): string {
    return [...fixture.nativeElement.querySelectorAll('.alert--error')].map((a) => a.textContent ?? '').join(' ');
  }

  it('renames the notebook, ignores a blank name and shows save errors', async () => {
    const fixture = create();
    button(fixture, 'Rename').click();
    fixture.detectChanges();
    await fixture.whenStable();

    type(fixture, 'input[name="title"]', '   ');
    submit(fixture, 'form.notebook-edit');
    http.expectNone('/api/v1/notebooks/nb1');

    type(fixture, 'input[name="title"]', ' SCS 2027 ');
    type(fixture, 'input[name="description"]', '  ');
    submit(fixture, 'form.notebook-edit');
    const failed = http.expectOne({ method: 'PATCH', url: '/api/v1/notebooks/nb1' });
    expect(failed.request.body).toEqual({ title: 'SCS 2027', description: null, expectedVersion: 0 });
    failed.flush({ code: 'NOTEBOOK_CONFLICT', detail: 'Changed elsewhere' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(errorText(fixture)).toContain('changed elsewhere');

    submit(fixture, 'form.notebook-edit');
    http.expectOne({ method: 'PATCH', url: '/api/v1/notebooks/nb1' }).flush({ ...NOTEBOOK, title: 'SCS 2027', version: 1 });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form.notebook-edit')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('SCS 2027');

    button(fixture, 'Rename').click();
    fixture.detectChanges();
    button(fixture, 'Cancel').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form.notebook-edit')).toBeNull();
  });

  it('deletes the notebook only after confirmation and returns to the list', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const fixture = create();

    button(fixture, 'Delete').click();
    http.expectNone({ method: 'DELETE', url: '/api/v1/notebooks/nb1' });

    confirm.mockReturnValue(true);
    button(fixture, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/notebooks/nb1' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(errorText(fixture)).not.toBe('');
    expect(navigate).not.toHaveBeenCalled();

    button(fixture, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/notebooks/nb1' }).flush(null);
    expect(navigate).toHaveBeenCalledWith(['/notebooks']);
    confirm.mockRestore();
  });

  function indexButtonFor(fixture: { nativeElement: HTMLElement }): HTMLButtonElement {
    return [...fixture.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Index') as HTMLButtonElement;
  }

  it('removes a source and queues indexing for one that is not indexed', () => {
    const fixture = create();
    const indexButton = [...fixture.nativeElement.querySelectorAll('button')].filter((b: HTMLButtonElement) => b.textContent?.trim() === 'Index');
    expect(indexButton.length).toBe(1);
    (indexButton[0] as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/knowledge/index/emails/m1' }).flush({});
    http.expectOne('/api/v1/notebooks/nb1').flush(NOTEBOOK);
    http.expectOne('/api/v1/notebooks/nb1/messages').flush([]);
    http.expectOne('/api/v1/notebooks/nb1/notes').flush([]);
    fixture.detectChanges();

    indexButtonFor(fixture).click();
    http.expectOne({ method: 'POST', url: '/api/v1/knowledge/index/emails/m1' }).flush({}, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    expect(errorText(fixture)).toContain('Could not queue indexing');

    const removes = [...fixture.nativeElement.querySelectorAll('button')].filter((b: HTMLButtonElement) => b.textContent?.trim() === 'Remove');
    (removes[1] as HTMLButtonElement).click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/notebooks/nb1/sources/m1' }).flush({ ...NOTEBOOK, sources: [NOTEBOOK.sources[0]] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).not.toContain('Bản tin SSI');

    (removes[0] as HTMLButtonElement).click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/notebooks/nb1/sources/d1' }).flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(errorText(fixture)).toContain('Could not remove the source');
    expect(fixture.nativeElement.textContent).toContain('TCBS SCS cập nhật');
  });

  it('adds sources by filter, searches emails and reports picker errors', async () => {
    const fixture = create([], []);
    button(fixture, 'Add sources').click();
    http.expectOne((r) => r.url === '/api/v1/documents').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    http.expectOne((r) => r.url === '/api/v1/notes').flush({}, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(errorText(fixture)).not.toBe('');

    button(fixture, 'Emails').click();
    fixture.detectChanges();
    await fixture.whenStable();
    type(fixture, 'input[name="q"]', 'SSI');
    submit(fixture, 'form.picker__search');
    const emails = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(emails.request.params.get('q')).toBe('SSI');
    emails.flush({
      content: [{ id: 'm2', subject: 'Bản tin mới', senderName: 'SSI', senderAddress: 'r@ssi.com.vn', sentAt: '2026-10-26T01:00:00Z', importedAt: '2026-10-26T01:00:00Z', brokerage: 'SSI', parsingStatus: 'PARSED', linkCount: 0, researchLinkCount: 0, attachmentCount: 0, researchItemCount: 0, hasPdfAttachments: false }],
      page: 0,
      size: 50,
      totalElements: 1,
      totalPages: 1,
    });
    fixture.detectChanges();
    const box = fixture.nativeElement.querySelector('.picker__list input[type="checkbox"]') as HTMLInputElement;
    box.click();
    box.click();
    fixture.detectChanges();
    expect(button(fixture, 'Add 0 selected').disabled).toBe(true);

    button(fixture, 'By filter').click();
    fixture.detectChanges();
    await fixture.whenStable();
    submit(fixture, 'form.picker__filter');
    http.expectNone('/api/v1/notebooks/nb1/sources');

    type(fixture, 'input[name="ticker"]', 'SCS');
    type(fixture, 'select[name="sourceType"]', 'EMAIL');
    submit(fixture, 'form.picker__filter');
    const add = http.expectOne('/api/v1/notebooks/nb1/sources');
    expect(add.request.body).toEqual({ filter: { ticker: 'SCS', sourceType: 'EMAIL' } });
    add.flush({}, { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(errorText(fixture)).not.toBe('');

    submit(fixture, 'form.picker__filter');
    http.expectOne('/api/v1/notebooks/nb1/sources').flush(NOTEBOOK);
    fixture.detectChanges();
    expect(button(fixture, 'Add sources')).toBeTruthy();
  });

  it('clears the conversation after confirmation and restores a question that failed', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const fixture = create();
    button(fixture, 'Clear conversation').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/notebooks/nb1/messages' }).flush(null);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Ask anything about the sources in this notebook.');
    confirm.mockRestore();

    await fixture.whenStable();
    type(fixture, 'textarea[name="question"]', 'Có gì mới?');
    const textarea = fixture.nativeElement.querySelector('textarea[name="question"]') as HTMLTextAreaElement;
    textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true }));
    fixture.detectChanges();
    http.expectOne('/api/v1/notebooks/nb1/ask').flush({}, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(errorText(fixture)).not.toBe('');
    expect((fixture.nativeElement.querySelector('textarea[name="question"]') as HTMLTextAreaElement).value).toBe('Có gì mới?');
  });

  it('shows load errors for the notebook, the conversation and the notes', () => {
    const fixture = TestBed.createComponent(NotebookDetailPage);
    fixture.componentRef.setInput('id', 'nb1');
    fixture.detectChanges();
    http.expectOne('/api/v1/notebooks/nb1').flush({}, { status: 404, statusText: 'Not Found' });
    http.expectOne('/api/v1/notebooks/nb1/messages').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne('/api/v1/notebooks/nb1/notes').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(errorText(fixture)).toContain('Could not load the notebook.');
  });

  it('renders summary and FAQ notes, retries a failed note and asks a suggested question', () => {
    const summary: Note = { ...CONSENSUS_NOTE, id: 's1', kind: 'SUMMARY', ticker: null, evidenceStatus: 'SUPPORTED', limitations: [],
      content: { points: [{ text: 'TCBS khuyến nghị Mua [S1].', evidenceStatus: 'SUPPORTED', labels: ['S1'] }] } };
    const faq: Note = { ...CONSENSUS_NOTE, id: 'f1', kind: 'FAQ', ticker: null, limitations: [],
      content: { items: [{ question: 'Giá mục tiêu là bao nhiêu?', answer: 'TCBS: 80.000 đồng [S1].', evidenceStatus: 'SUPPORTED', labels: ['S1'] }] } };
    const failed: Note = { ...CONSENSUS_NOTE, id: 'x1', kind: 'SUMMARY', status: 'FAILED', content: null, errorSummary: 'Model unavailable',
      limitations: [], citations: [] };
    const fixture = create([QUESTION, ANSWER], [summary, faq, failed]);
    button(fixture, 'Notes').click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-note="s1"]').textContent).toContain('TCBS khuyến nghị Mua');
    expect(fixture.nativeElement.querySelector('[data-note="f1"]').textContent).toContain('Giá mục tiêu là bao nhiêu?');
    expect(fixture.nativeElement.querySelector('[data-note="x1"]').textContent).toContain('Model unavailable');

    button(fixture, 'Retry').click();
    http.expectOne({ method: 'POST', url: '/api/v1/notebooks/nb1/notes/x1/retry' }).flush({}, { status: 429, statusText: 'Too Many' });
    fixture.detectChanges();
    expect(errorText(fixture)).not.toBe('');
    button(fixture, 'Retry').click();
    http.expectOne({ method: 'POST', url: '/api/v1/notebooks/nb1/notes/x1/retry' }).flush({ ...failed, status: 'DONE',
      content: { points: [] } });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-note="x1"]').textContent).not.toContain('Model unavailable');

    button(fixture, 'Ask this').click();
    const ask = http.expectOne('/api/v1/notebooks/nb1/ask');
    expect(ask.request.body).toEqual({ question: 'Giá mục tiêu là bao nhiêu?' });
    ask.flush({ question: QUESTION, answer: ANSWER, coverageGaps: [], disclaimer: 'x' });
  });

  it('does not request a consensus note without a ticker and reports request errors', () => {
    const fixture = create([], []);
    button(fixture, 'Notes').click();
    fixture.detectChanges();
    const cards = [...fixture.nativeElement.querySelectorAll('.nb-card')] as HTMLElement[];
    (cards[0].querySelector('button') as HTMLButtonElement).click();
    const request = http.expectOne('/api/v1/notebooks/nb1/notes');
    expect(request.request.body).toEqual({ kind: 'SUMMARY' });
    request.flush({}, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(errorText(fixture)).not.toBe('');
  });
  it('searches personal notes, adds by brokerage and dates only, and keeps loaded lists when the picker reopens', async () => {
    const fixture = create([], []);
    button(fixture, 'Add sources').click();
    http.expectOne((r) => r.url === '/api/v1/documents').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    http.expectOne((r) => r.url === '/api/v1/notes').flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.textContent).toContain('No documents in the library.');
    button(fixture, 'Emails').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No emails found.');

    button(fixture, 'Your notes').click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.textContent).toContain('No personal notes.');
    type(fixture, 'input[name="noteQ"]', 'QQX');
    submit(fixture, 'form.picker__search');
    const notes = http.expectOne((r) => r.url === '/api/v1/notes');
    expect(notes.request.params.get('q')).toBe('QQX');
    notes.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });

    button(fixture, 'By filter').click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(button(fixture, 'Add 0 selected')).toBeUndefined();
    type(fixture, 'input[name="brokerage"]', 'TCBS');
    type(fixture, 'input[name="from"]', '2026-10-01');
    type(fixture, 'input[name="to"]', '2026-10-31');
    submit(fixture, 'form.picker__filter');
    const add = http.expectOne('/api/v1/notebooks/nb1/sources');
    expect(add.request.body).toEqual({ filter: { brokerage: 'TCBS', from: '2026-10-01', to: '2026-10-31' } });
    add.flush(NOTEBOOK);
    fixture.detectChanges();

    button(fixture, 'Add sources').click();
    fixture.detectChanges();
    http.expectNone((r) => r.url === '/api/v1/documents' || r.url === '/api/v1/emails' || r.url === '/api/v1/notes');
    button(fixture, 'Cancel').click();
    fixture.detectChanges();
    expect(button(fixture, 'Add sources')).toBeTruthy();
  });

  it('switches between the chat and the notes studio', () => {
    const fixture = create();
    button(fixture, 'Notes').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('form.nb-ask')).toBeNull();
    button(fixture, 'Chat').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.assistant__turns')).not.toBeNull();
  });
});
