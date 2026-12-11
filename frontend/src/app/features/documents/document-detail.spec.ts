import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { page, researchDocument } from '../../testing/document-fixtures';
import { DocumentDetail } from './document-detail';

describe('DocumentDetail', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(DocumentDetail);
    fixture.componentRef.setInput('id', 'd1');
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  /** The workflow and index panels load their own status; their behaviour has its own specs. */
  function flushPanels(): void {
    http.expectOne('/api/v1/automation/workflows/d1').flush({}, { status: 404, statusText: 'Not Found' });
    http.expectOne('/api/v1/knowledge/documents/d1').flush({}, { status: 404, statusText: 'Not Found' });
  }

  it('shows the document metadata and the emails it came from', () => {
    const { fixture, el } = create();
    expect(el.textContent).toContain('Loading document');
    http.expectOne('/api/v1/documents/d1').flush(researchDocument());
    const sources = http.expectOne((r) => r.url === '/api/v1/emails');
    expect(sources.request.params.get('documentId')).toBe('d1');
    sources.flush(page([
      { id: 'm1', subject: null, senderName: null, senderAddress: 'research@ssi.com.vn', sentAt: null, importedAt: '2026-10-21T02:00:00Z' },
    ]));
    fixture.detectChanges();
    flushPanels();
    fixture.detectChanges();

    expect(el.querySelector('h1')?.textContent).toContain('ssi-fpt-2026.pdf');
    expect(el.textContent).toContain('SSI Research');
    expect(el.textContent).toContain('SHA-256 ' + 'a'.repeat(64));
    expect(el.querySelector('a[download]')?.getAttribute('href')).toBe('/api/v1/documents/d1/download');
    expect(el.querySelector('a[href="/emails/m1"]')?.textContent).toContain('(no subject)');
    expect(el.textContent).toContain('research@ssi.com.vn');
  });

  it('says when a document was uploaded directly and shows missing metadata as dashes', () => {
    const { fixture, el } = create();
    http.expectOne('/api/v1/documents/d1').flush(researchDocument({ brokerageCompany: null, ticker: null, publishedOn: null }));
    http.expectOne((r) => r.url === '/api/v1/emails').flush(page([]));
    fixture.detectChanges();
    flushPanels();
    fixture.detectChanges();
    expect(el.textContent).toContain('Uploaded directly');
    expect(el.querySelectorAll('dd')[0].textContent).toBe('—');
  });

  it('shows an error instead of the loading text when the document is missing', () => {
    const { fixture, el } = create();
    const sources = http.expectOne((r) => r.url === '/api/v1/emails');
    http.expectOne('/api/v1/documents/d1').flush({ detail: 'Document not found' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(sources.cancelled).toBe(true);
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(el.textContent).not.toContain('Loading document');
  });
});
