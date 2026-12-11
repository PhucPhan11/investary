import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { EmailInbox } from './email-inbox';

const emptyPage = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

describe('EmailInbox', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [EmailInbox],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  it('shows imported emails with link counts and status', async () => {
    const fixture = TestBed.createComponent(EmailInbox);
    fixture.detectChanges();

    http.expectOne('/api/v1/emails/senders').flush([{ address: 'noreply@tcbs.com.vn', name: 'Techcom Securities', messages: 1 }]);
    http.expectOne((r) => r.url === '/api/v1/emails').flush({
      ...emptyPage,
      totalElements: 1,
      totalPages: 1,
      content: [
        {
          id: 'e1',
          subject: 'Cơ hội đầu tư | 28/10/2026',
          senderName: 'Techcom Securities',
          senderAddress: 'noreply@tcbs.com.vn',
          sentAt: '2026-10-28T12:14:40Z',
          importedAt: '2026-10-29T08:00:00Z',
          brokerage: 'TCBS',
          parsingStatus: 'PARSED',
          statistics: { totalLinks: 34, researchLinks: 22, documents: 1, downloading: 1, failed: 0 },
        },
      ],
    });
    fixture.detectChanges();

    const row = (fixture.nativeElement as HTMLElement).querySelector('tbody tr')!;
    expect(row.textContent).toContain('Cơ hội đầu tư | 28/10/2026');
    expect(row.textContent).toContain('22');
    expect(row.textContent).toContain('Downloading');
  });

  it('debounces subject search and filters by sender', async () => {
    const fixture = TestBed.createComponent(EmailInbox);
    fixture.detectChanges();
    http.expectOne('/api/v1/emails/senders').flush([]);
    http.expectOne((r) => r.url === '/api/v1/emails').flush(emptyPage);

    const search = (fixture.nativeElement as HTMLElement).querySelector('input[type=search]') as HTMLInputElement;
    for (const value of ['C', 'Cơ', 'Cơ hội']) {
      search.value = value;
      search.dispatchEvent(new Event('input'));
    }
    vi.advanceTimersByTime(350);

    const searchRequests = http.match((r) => r.url === '/api/v1/emails');
    expect(searchRequests.length).toBe(1);
    expect(searchRequests[0].request.params.get('q')).toBe('Cơ hội');
    searchRequests[0].flush(emptyPage);

    const select = (fixture.nativeElement as HTMLElement).querySelector('select') as HTMLSelectElement;
    const option = document.createElement('option');
    option.value = 'noreply@tcbs.com.vn';
    select.appendChild(option);
    select.value = 'noreply@tcbs.com.vn';
    select.dispatchEvent(new Event('change'));

    const filtered = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(filtered.request.params.get('sender')).toBe('noreply@tcbs.com.vn');
    filtered.flush(emptyPage);
  });
  function summary(id: string, extra: object = {}) {
    return {
      id, subject: `Bản tin ${id}`, senderName: null, senderAddress: null, sentAt: null, importedAt: '2026-10-29T08:00:00Z', brokerage: null,
      parsingStatus: 'PARSED', statistics: { totalLinks: 1, researchLinks: 1, documents: 0, downloading: 0, failed: 0 }, ...extra,
    };
  }

  function start() {
    const fixture = TestBed.createComponent(EmailInbox);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  function deleteButton(el: HTMLElement, row = 0): HTMLButtonElement {
    return el.querySelectorAll('tbody tr')[row].querySelector('button.btn--danger') as HTMLButtonElement;
  }

  it('shows an empty inbox, a filtered empty result and a load error', () => {
    const { fixture, el } = start();
    expect(el.textContent).toContain('Loading emails');
    http.expectOne('/api/v1/emails/senders').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne((r) => r.url === '/api/v1/emails').flush(emptyPage);
    fixture.detectChanges();
    expect(el.textContent).toContain('No emails imported yet');
    expect(el.querySelectorAll('select option').length).toBe(1);

    const search = el.querySelector('input[type=search]') as HTMLInputElement;
    search.value = 'không có';
    search.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(300);
    http.expectOne((r) => r.url === '/api/v1/emails').flush(emptyPage);
    fixture.detectChanges();
    expect(el.textContent).toContain('No matching emails');

    search.value = 'lỗi';
    search.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(300);
    http.expectOne((r) => r.url === '/api/v1/emails').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    (el.querySelector('.alert--error button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')).toBeNull();
  });

  it('shows the processing state of each email and pages through the list', () => {
    const { fixture, el } = start();
    http.expectOne('/api/v1/emails/senders').flush([{ address: 'a@ssi.com.vn', name: null, messages: 3 }]);
    http.expectOne((r) => r.url === '/api/v1/emails').flush({
      content: [
        summary('e1', { subject: null, senderAddress: 'a@ssi.com.vn', statistics: { totalLinks: 1, researchLinks: 1, documents: 0, downloading: 0, failed: 2 } }),
        summary('e2', { parsingStatus: 'PARTIAL' }),
      ],
      page: 0, size: 20, totalElements: 25, totalPages: 2,
    });
    fixture.detectChanges();
    const rows = el.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('(no subject)');
    expect(rows[0].textContent).toContain('a@ssi.com.vn');
    expect(rows[0].textContent).toContain('Failed');
    expect(rows[1].textContent).toContain('—');
    expect(el.querySelector('select')?.textContent).toContain('a@ssi.com.vn (3)');
    expect(el.textContent).toContain('25 total');

    const next = [...el.querySelectorAll('app-pager button')].find((b) => b.textContent?.includes('Next')) as HTMLButtonElement;
    next.click();
    const second = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(second.request.params.get('page')).toBe('1');
    second.flush({ ...emptyPage, content: [summary('e21')], page: 1, totalElements: 21, totalPages: 2 });
  });

  it('deletes an email after confirmation, steps back from an emptied last page and reports failures', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const { fixture, el } = start();
    http.expectOne('/api/v1/emails/senders').flush([]);
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ ...emptyPage, content: [summary('e21')], page: 1, totalElements: 21, totalPages: 2 });
    fixture.detectChanges();

    deleteButton(el).click();
    http.expectNone({ method: 'DELETE' });

    confirm.mockReturnValue(true);
    deleteButton(el).click();
    fixture.detectChanges();
    expect(deleteButton(el).textContent).toContain('Deleting');
    http.expectOne({ method: 'DELETE', url: '/api/v1/emails/e21' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();

    deleteButton(el).click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/emails/e21' }).flush(null);
    const reload = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(reload.request.params.get('page')).toBe('0');
    reload.flush({ ...emptyPage, content: [summary('e1')], totalElements: 20, totalPages: 1 });
    http.expectOne('/api/v1/emails/senders').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('"Bản tin e21" was deleted');
    confirm.mockRestore();
  });

  it('opens an email after importing it and refreshes the senders', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const { fixture, el } = start();
    http.expectOne('/api/v1/emails/senders').flush([]);
    http.expectOne((r) => r.url === '/api/v1/emails').flush(emptyPage);
    const input = el.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'a.eml')] });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    ([...el.querySelectorAll('app-email-import-panel button')].find((b) => b.textContent?.includes('Import')) as HTMLButtonElement).click();
    http.expectOne('/api/v1/emails/import').flush({ id: 'e5' });
    http.expectOne('/api/v1/emails/senders').flush([]);
    expect(navigate).toHaveBeenCalledWith(['/emails', 'e5']);
  });
});
