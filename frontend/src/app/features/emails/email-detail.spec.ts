import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { EmailDetail } from './email-detail';

const email = {
  id: 'e1',
  subject: 'Cơ hội đầu tư',
  senderName: 'Techcom Securities',
  senderAddress: 'noreply@tcbs.com.vn',
  sentAt: '2026-10-28T12:14:40Z',
  importedAt: '2026-10-29T08:00:00Z',
  brokerage: 'TCBS',
  parsingStatus: 'PARSED',
  statistics: { totalLinks: 2, researchLinks: 1, documents: 0, downloading: 0, failed: 0 },
  recipients: [],
  messageId: null,
  languages: ['vi'],
  originalFilename: 'x.eml',
  fileSize: 100,
  contentSha256: 'a'.repeat(64),
  parsingError: null,
  hasHtml: true,
  normalizedText: 'VN-Index: Tăng 0,5%',
  attachments: [],
  sameMessageIdAs: [],
};

const indexed = {
  id: 'k1', sourceType: 'EMAIL', sourceId: 'e1', status: 'INDEXED', statusReason: null, indexVersion: 'v',
  currentVersion: true, chunkCount: 4, pageCount: null, attempts: 1, maxAttempts: 3, lastError: null,
  requestedAt: null, startedAt: null, completedAt: '2026-10-29T08:00:00Z', nextAttemptAt: null,
};

function link(status: string, category = 'STOCK_RESEARCH') {
  return {
    id: category === 'PROMOTION' ? 'l2' : 'l1',
    position: 0,
    displayText: category === 'PROMOTION' ? 'Ưu đãi margin' : 'IMP - Cập nhật KQKD',
    originalUrl: 'https://tracker/x',
    targetUrl: 'https://www.tcbs.com.vn/a.pdf',
    host: 'www.tcbs.com.vn',
    section: '1. Báo cáo phân tích mới',
    language: 'vi',
    category,
    classificationRule: 'stock.ticker',
    tickerHint: 'IMP',
    status,
    discoveredAt: '2026-10-29T08:00:00Z',
    lastAttemptAt: null,
    errorMessage: status === 'FAILED' ? 'The link has expired' : null,
    documentId: status === 'DOWNLOADED' ? 'd1' : null,
    download: null,
  };
}

describe('EmailDetail', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [EmailDetail],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function flushInitial(
    links: unknown[],
    fixture?: { detectChanges(): void },
    extra: { email?: object; documents?: unknown[]; items?: unknown[] } = {},
  ): void {
    http.expectOne('/api/v1/emails/e1').flush({ ...email, ...extra.email });
    http.expectOne('/api/v1/emails/e1/links').flush(links);
    http.expectOne('/api/v1/emails/e1/documents').flush(extra.documents ?? []);
    http.expectOne('/api/v1/emails/e1/research-items').flush(extra.items ?? []);
    fixture?.detectChanges();
    http.expectOne('/api/v1/knowledge/emails/e1').flush(indexed);
    http.expectOne('/api/v1/automation/workflows/e1').flush({
      id: 'w1',
      sourceType: 'EMAIL',
      sourceId: 'e1',
      status: 'COMPLETED',
      trigger: 'EMAIL_IMPORT',
      processingVersion: 'w1',
      startedAt: null,
      completedAt: null,
      updatedAt: null,
      importedBeforeAutomation: false,
      stages: [],
      matches: [],
      jobs: [],
    });
  }

  async function render() {
    const fixture = TestBed.createComponent(EmailDetail);
    fixture.componentRef.setInput('id', 'e1');
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('hides promotion links by default and shows a retry action for failed downloads', async () => {
    const fixture = await render();
    flushInitial([link('FAILED'), link('SKIPPED', 'PROMOTION')], fixture);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('tbody tr').length).toBe(1);
    expect(el.textContent).toContain('The link has expired');
    expect(el.querySelector('tbody button')?.textContent?.trim()).toBe('Retry');
    expect(el.textContent).toContain('Show navigation & promotion links (1)');
  });

  it('requests a download and polls until the report is stored', async () => {
    const fixture = await render();
    flushInitial([link('READY')], fixture);
    fixture.detectChanges();

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('tbody button')!.click();
    http.expectOne('/api/v1/emails/e1/links/l1/download').flush(link('DOWNLOADING'), { status: 202, statusText: 'Accepted' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Downloading');

    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/emails/e1/links').flush([link('DOWNLOADED')]);
    http.expectOne('/api/v1/emails/e1/documents').flush([]);
    http.expectOne('/api/v1/emails/e1').flush(email);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Downloaded');
    vi.advanceTimersByTime(5000);
    http.expectNone('/api/v1/emails/e1/links');
  });
  function buttonByText(fixture: { nativeElement: HTMLElement }, text: string): HTMLButtonElement {
    return [...fixture.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(text)) as HTMLButtonElement;
  }

  function item(id: string, language: string | null, extra: object = {}) {
    return {
      id, itemType: 'STOCK_RECOMMENDATION', ticker: 'IMP', brokerage: 'TCBS', publishedAt: null, title: null, content: `Nội dung ${id}`,
      structuredData: null, extractionMethod: 'rule', sourceLocation: `section ${id}`, language, ...extra,
    };
  }

  it('shows an error when the email cannot be loaded', async () => {
    const fixture = await render();
    expect(fixture.nativeElement.textContent).toContain('Loading email');
    const requests = ['links', 'documents', 'research-items'].map((path) => http.expectOne(`/api/v1/emails/e1/${path}`));
    http.expectOne('/api/v1/emails/e1').flush({}, { status: 404, statusText: 'Not Found' });
    expect(requests.every((r) => r.cancelled)).toBe(true);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(fixture.nativeElement.querySelector('h1')).toBeNull();
  });

  it('shows header facts, linked reports, attachments and the plain text fallback', async () => {
    const fixture = await render();
    flushInitial([], fixture, {
      email: {
        subject: null, senderName: null, sentAt: null, brokerage: null, languages: [], hasHtml: false, normalizedText: null,
        parsingError: 'Charset fallback used', sameMessageIdAs: ['e9'],
        attachments: [
          { id: 'a1', position: 0, filename: null, contentType: 'image/png', size: 2048, disposition: 'INLINE', documentId: null, importError: null },
          { id: 'a2', position: 1, filename: 'bao-cao.pdf', contentType: 'application/pdf', size: 4096, disposition: 'ATTACHMENT', documentId: 'd7', importError: 'Not a PDF' },
        ],
      },
      documents: [
        { documentId: 'd7', originalFilename: 'bao-cao.pdf', fileSize: 4096, brokerageCompany: 'TCBS', reportType: null, ticker: 'IMP', publishedOn: null,
          uploadedAt: '2026-10-29T08:00:00Z', relationshipType: 'ATTACHMENT', sourceLinkId: null, sourceAttachmentId: 'a2', linkedAt: '2026-10-29T08:00:00Z' },
        { documentId: 'd8', originalFilename: 'imp.pdf', fileSize: 1024, brokerageCompany: 'TCBS', reportType: null, ticker: null, publishedOn: null,
          uploadedAt: '2026-10-29T08:00:00Z', relationshipType: 'LINKED_REPORT', sourceLinkId: 'l1', sourceAttachmentId: null, linkedAt: '2026-10-29T08:00:00Z' },
      ],
    });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('(no subject)');
    expect(el.textContent).toContain('noreply@tcbs.com.vn');
    expect(el.textContent).toContain('Parsing notes: Charset fallback used');
    expect(el.querySelector('a[href="/emails/e9"]')).not.toBeNull();
    expect(el.textContent).toContain('No links found');
    expect(el.textContent).toContain('Attachment');
    expect(el.textContent).toContain('Downloaded from link');
    expect(el.querySelector('a[href="/api/v1/documents/d8/file"], a[download][href*="d8"]')).not.toBeNull();
    expect(el.textContent).toContain('(unnamed)');
    expect(el.textContent).toContain('inline');
    expect(el.textContent).toContain('Not a PDF');
    expect(el.querySelector('a[href="/documents/d7"]')).not.toBeNull();
    expect(el.querySelector('pre.email-text')?.textContent).toContain('(no readable text)');
    expect(el.textContent).not.toContain('Safe HTML preview');
  });

  it('switches to the sandboxed HTML preview', async () => {
    const fixture = await render();
    flushInitial([], fixture);
    fixture.detectChanges();
    buttonByText(fixture, 'Safe HTML preview').click();
    fixture.detectChanges();
    const frame = fixture.nativeElement.querySelector('iframe.email-frame') as HTMLIFrameElement;
    expect(frame.getAttribute('sandbox')).toBe('allow-popups allow-popups-to-escape-sandbox');
    expect(frame.getAttribute('src')).toContain('/api/v1/emails/e1/html');
    buttonByText(fixture, 'Text').click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('pre.email-text')?.textContent).toContain('VN-Index');
  });

  it('reveals hidden promotion links, opens stored reports and reports a failed download request', async () => {
    const fixture = await render();
    flushInitial([link('DOWNLOADED'), link('DISCOVERED', 'PROMOTION')], fixture);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('a[href="/documents/d1"]')).not.toBeNull();

    buttonByText(fixture, 'Show navigation').click();
    fixture.detectChanges();
    expect(el.querySelectorAll('tbody tr').length).toBe(2);
    expect(el.textContent).toContain('Ưu đãi margin');

    buttonByText(fixture, 'Download').click();
    fixture.detectChanges();
    expect(buttonByText(fixture, 'Download').disabled).toBe(true);
    http.expectOne('/api/v1/emails/e1/links/l2/download').flush({ detail: 'Domain not allowed' }, { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(buttonByText(fixture, 'Download').disabled).toBe(false);

    buttonByText(fixture, 'Hide navigation').click();
    fixture.detectChanges();
    expect(el.querySelectorAll('tbody tr').length).toBe(1);
  });

  it('keeps polling after a failed refresh while a download is running', async () => {
    const fixture = await render();
    flushInitial([{ ...link('DOWNLOADING'), download: { attempts: 0, maxAttempts: 3 } }], fixture);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('attempt 1 of 3');

    vi.advanceTimersByTime(2000);
    const others = [http.expectOne('/api/v1/emails/e1/documents'), http.expectOne('/api/v1/emails/e1')];
    http.expectOne('/api/v1/emails/e1/links').flush({}, { status: 500, statusText: 'Error' });
    expect(others.every((r) => r.cancelled)).toBe(true);
    vi.advanceTimersByTime(2000);
    http.expectOne('/api/v1/emails/e1/links').flush([link('FAILED')]);
    http.expectOne('/api/v1/emails/e1/documents').flush([]);
    http.expectOne('/api/v1/emails/e1').flush(email);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Retry');
    fixture.destroy();
  });

  it('shows source recommendations, source-provided translations and hides other-language items', async () => {
    const fixture = await render();
    flushInitial([], fixture, {
      items: [
        item('i1', 'en', { title: 'IMP update', structuredData: { sourceRecommendation: 'BUY', translations: { vi: { sourceRecommendation: 'MUA', content: 'x' } } } }),
        item('i2', 'vi', { brokerage: null, structuredData: { sourceRecommendation: 'MUA', translations: { en: { content: 'Translated by TCBS', sourceRecommendation: 'BUY' } } } }),
        item('i3', 'vi'),
        item('i4', null, { itemType: 'MARKET_UPDATE', ticker: null }),
      ],
    });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const text = () => el.textContent ?? '';
    expect(el.querySelectorAll('li.item').length).toBe(3);
    expect(text()).toContain('TCBS states: BUY');
    expect(text()).toContain('(vi: MUA)');
    expect(text()).toContain('The source states: BUY');
    expect(text()).toContain('Translated by TCBS');
    expect(text()).toContain('Source-provided translation (en)');
    expect(text()).toContain('not advice from Investary');
    expect(text()).not.toContain('Nội dung i3');

    buttonByText(fixture, 'Show original').click();
    fixture.detectChanges();
    expect(text()).toContain('Nội dung i2');
    expect(text()).toContain('The source states: MUA');
    buttonByText(fixture, 'Show source translation').click();
    fixture.detectChanges();
    expect(text()).toContain('Translated by TCBS');

    buttonByText(fixture, 'Show all languages (1 more)').click();
    fixture.detectChanges();
    expect(text()).toContain('Nội dung i3');
    buttonByText(fixture, 'Show only items in this language').click();
    fixture.detectChanges();
    expect(text()).not.toContain('Nội dung i3');
  });

  it('deletes the email only after confirmation and keeps it when deleting fails', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const fixture = await render();
    flushInitial([], fixture);
    fixture.detectChanges();

    buttonByText(fixture, 'Delete').click();
    expect(confirm.mock.calls[0][0]).toContain('Cơ hội đầu tư');
    http.expectNone({ method: 'DELETE', url: '/api/v1/emails/e1' });

    confirm.mockReturnValue(true);
    buttonByText(fixture, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/emails/e1' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(navigate).not.toHaveBeenCalled();

    buttonByText(fixture, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/emails/e1' }).flush(null);
    expect(navigate).toHaveBeenCalledWith(['/emails']);
    confirm.mockRestore();
  });
});
