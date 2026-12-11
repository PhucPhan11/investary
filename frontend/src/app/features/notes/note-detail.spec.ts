import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { NoteDetail } from '../../core/models/note.model';
import { NoteDetailPage } from './note-detail';

const NOTE: NoteDetail = {
  id: 'n1', kind: 'TICKER', title: 'SCS', ticker: 'SCS', noteDate: '2026-10-28', entryCount: 2, importedAt: '2026-10-29T02:00:00Z',
  updatedAt: '2026-10-29T03:00:00Z',
  sections: [
    { label: '2026-10-28', date: '2026-10-28', text: 'TCBS: Chờ mua <b>không phải HTML</b>' },
    { label: 'Ghi chú chung', date: null, text: 'Theo dõi sản lượng hàng hóa' },
  ],
};

describe('NoteDetailPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create(id = 'n1') {
    const fixture = TestBed.createComponent(NoteDetailPage);
    fixture.componentRef.setInput('id', id);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows the note as plain-text sections labelled as the user\'s own note', () => {
    const { fixture, el } = create();
    expect(el.textContent).toContain('Loading note');
    http.expectOne('/api/v1/notes/n1').flush(NOTE);
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/notes/n1').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();

    expect(el.querySelector('h1')?.textContent).toContain('SCS');
    expect(el.textContent).toContain('Tickers');
    expect(el.textContent).toContain('latest entry');
    expect(el.textContent).toContain('not Investary recommendations');
    const sections = el.querySelectorAll('pre.note-section__text');
    expect(sections.length).toBe(2);
    expect(sections[0].textContent).toBe('TCBS: Chờ mua <b>không phải HTML</b>');
    expect(sections[0].querySelector('b')).toBeNull();
  });

  it('says when a note has no text and omits the optional facts', () => {
    const { fixture, el } = create();
    http.expectOne('/api/v1/notes/n1').flush({ ...NOTE, kind: 'THEME', ticker: null, noteDate: null, sections: [] });
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/notes/n1').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el.textContent).toContain('This note has no text.');
    expect(el.textContent).not.toContain('latest entry');
    expect(el.querySelector('.page-subtitle > .tag')).toBeNull();
    expect(el.textContent).toContain('Themes');
  });

  it('shows an error for a missing note and loads the next one when the id changes', () => {
    const { fixture, el } = create('gone');
    http.expectOne('/api/v1/notes/gone').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(el.textContent).not.toContain('Loading note');

    fixture.componentRef.setInput('id', 'n1');
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')).toBeNull();
    http.expectOne('/api/v1/notes/n1').flush(NOTE);
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/notes/n1').flush({}, { status: 404, statusText: 'Not Found' });
    expect(el.querySelector('h1')?.textContent).toContain('SCS');
  });
});
