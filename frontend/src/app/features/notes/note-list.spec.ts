import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { NoteSummary } from '../../core/models/note.model';
import { NoteList } from './note-list';

const NOTE: NoteSummary = {
  id: 'n1',
  kind: 'TICKER',
  title: 'QQX: Công ty Giả lập',
  ticker: 'QQX',
  noteDate: '2026-11-05',
  entryCount: 2,
  importedAt: '2026-12-01T00:00:00Z',
  updatedAt: '2026-12-01T00:00:00Z',
};

function page(content: NoteSummary[]) {
  return { content, page: 0, size: 50, totalElements: content.length, totalPages: content.length ? 1 : 0 };
}

describe('NoteList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function start() {
    const fixture = TestBed.createComponent(NoteList);
    fixture.detectChanges();
    return fixture;
  }

  it('lists notes with their kind counts and links', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([NOTE]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: true, total: 1, byKind: { DAILY: 0, TICKER: 1, THEME: 0 } });
    fixture.detectChanges();

    const text: string = fixture.nativeElement.textContent.replace(/\s+/g, ' ');
    expect(text).toContain('QQX: Công ty Giả lập');
    expect(text).toContain('Tickers (1)');
    expect(fixture.nativeElement.querySelector('a[href="/notes/n1"]')).not.toBeNull();
  });

  it('filters by kind', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([NOTE]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: true, total: 1, byKind: { DAILY: 0, TICKER: 1, THEME: 0 } });
    fixture.detectChanges();

    const daily = [...fixture.nativeElement.querySelectorAll('[role="tab"]')].find((b: HTMLElement) =>
      b.textContent?.trim().startsWith('Daily'),
    ) as HTMLButtonElement;
    daily.click();
    const request = http.expectOne((r) => r.url === '/api/v1/notes');
    expect(request.request.params.get('kind')).toBe('DAILY');
    request.flush(page([]));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No matching notes');
  });

  it('syncs the notes folder and reports the counts', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: true, total: 0, byKind: { DAILY: 0, TICKER: 0, THEME: 0 } });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No notes yet');

    const sync = [...fixture.nativeElement.querySelectorAll('button')].find((b: HTMLElement) =>
      b.textContent?.includes('Sync notes'),
    ) as HTMLButtonElement;
    sync.click();
    const request = http.expectOne('/api/v1/notes/sync');
    expect(request.request.method).toBe('POST');
    request.flush({ rootFound: true, scanned: 4, added: 3, updated: 0, unchanged: 0, removed: 0, skipped: 0, invalid: 1 });
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([NOTE]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: true, total: 1, byKind: { DAILY: 0, TICKER: 1, THEME: 0 } });
    fixture.detectChanges();

    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('3 added');
    expect(text).toContain('1 file(s) ignored');
    expect(text).toContain('QQX: Công ty Giả lập');
  });

  it('explains a missing notes folder', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: false, total: 0, byKind: { DAILY: 0, TICKER: 0, THEME: 0 } });
    fixture.detectChanges();

    (fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement).click();
    http.expectOne('/api/v1/notes/sync').flush({ rootFound: false, scanned: 0, added: 0, updated: 0, unchanged: 0, removed: 0, skipped: 0, invalid: 0 });
    http.expectOne((r) => r.url === '/api/v1/notes').flush(page([]));
    http.expectOne('/api/v1/notes/overview').flush({ rootFound: false, total: 0, byKind: { DAILY: 0, TICKER: 0, THEME: 0 } });
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('The notes folder does not exist');
  });
});
