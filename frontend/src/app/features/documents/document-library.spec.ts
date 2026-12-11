import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { page, researchDocument } from '../../testing/document-fixtures';
import { DocumentLibrary } from './document-library';

describe('DocumentLibrary', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  const list = () => http.expectOne((r) => r.url === '/api/v1/documents' && r.method === 'GET');

  function create() {
    const fixture = TestBed.createComponent(DocumentLibrary);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('lists documents with their metadata, download link and paging', () => {
    const { fixture, el } = create();
    expect(el.textContent).toContain('Loading documents');
    const first = list();
    expect(first.request.params.get('size')).toBe('20');
    first.flush(page([researchDocument(), researchDocument({ id: 'd2', originalFilename: 'macro.pdf', brokerageCompany: null, ticker: null, reportType: null })], { totalElements: 25, totalPages: 2 }));
    fixture.detectChanges();

    const rows = el.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('FPT');
    expect(rows[0].querySelector('a[download]')?.getAttribute('href')).toBe('/api/v1/documents/d1/download');
    expect(rows[1].textContent).toContain('—');
    expect(el.textContent).toContain('25 total');

    ([...el.querySelectorAll('app-pager button')].find((b) => b.textContent?.includes('Next')) as HTMLButtonElement).click();
    const second = list();
    expect(second.request.params.get('page')).toBe('1');
    second.flush(page([], { page: 1, totalElements: 20, totalPages: 1 }));
  });

  it('shows the empty library and a load error', () => {
    const { fixture, el } = create();
    list().flush(page([]));
    fixture.detectChanges();
    expect(el.textContent).toContain('Your library is empty');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const failed = create();
    list().flush({}, { status: 500, statusText: 'Error' });
    failed.fixture.detectChanges();
    expect(failed.el.querySelector('.alert--error')?.textContent).toContain('load documents');
  });

  it('deletes after confirmation, steps back from an emptied page and reports failures', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const { fixture, el } = create();
    list().flush(page([researchDocument({ id: 'd21' })], { page: 1, totalElements: 21, totalPages: 2 }));
    fixture.detectChanges();
    const remove = () => el.querySelector('tbody button.btn--danger') as HTMLButtonElement;

    remove().click();
    expect(confirm.mock.calls[0][0]).toContain('ssi-fpt-2026.pdf');
    http.expectNone({ method: 'DELETE' });

    confirm.mockReturnValue(true);
    remove().click();
    fixture.detectChanges();
    expect(remove().textContent).toContain('Deleting');
    http.expectOne({ method: 'DELETE', url: '/api/v1/documents/d21' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('delete the document');

    remove().click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/documents/d21' }).flush(null);
    const reload = list();
    expect(reload.request.params.get('page')).toBe('0');
    reload.flush(page([researchDocument()]));
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('"ssi-fpt-2026.pdf" was deleted');
    confirm.mockRestore();
  });

  it('reloads the first page after an upload', () => {
    const { fixture, el } = create();
    list().flush(page([]));
    const input = el.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['%PDF'], 'new.pdf', { type: 'application/pdf' })] });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    (el.querySelector('app-upload-panel form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: '/api/v1/documents' }).flush(researchDocument({ originalFilename: 'new.pdf' }));
    list().flush(page([researchDocument({ originalFilename: 'new.pdf' })]));
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('"new.pdf" was uploaded');
  });
});
