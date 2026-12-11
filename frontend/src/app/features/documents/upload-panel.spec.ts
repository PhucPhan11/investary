import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { ResearchDocument } from '../../core/models/document.model';
import { researchDocument } from '../../testing/document-fixtures';
import { MAX_UPLOAD_BYTES, UploadPanel } from './upload-panel';

describe('UploadPanel', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(UploadPanel);
    const uploaded: ResearchDocument[] = [];
    fixture.componentInstance.uploaded.subscribe((d) => uploaded.push(d));
    fixture.detectChanges();
    return { fixture, uploaded, el: fixture.nativeElement as HTMLElement };
  }

  function pick(fixture: { nativeElement: HTMLElement; detectChanges(): void }, file: File | null): void {
    const input = fixture.nativeElement.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: file ? [file] : [], configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function setField(fixture: { nativeElement: HTMLElement; detectChanges(): void }, name: string, value: string): void {
    const field = fixture.nativeElement.querySelector(`[formControlName="${name}"]`) as HTMLInputElement | HTMLSelectElement;
    field.value = value;
    field.dispatchEvent(new Event(field.tagName === 'SELECT' ? 'change' : 'input'));
    field.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
  }

  const submitButton = (el: HTMLElement) => el.querySelector('button[type="submit"]') as HTMLButtonElement;
  const pdf = (name = 'fpt.pdf') => new File(['%PDF-1.7'], name, { type: 'application/pdf' });

  it('accepts only PDFs within the upload limit', () => {
    const { fixture, el } = create();
    expect(submitButton(el).disabled).toBe(true);

    pick(fixture, new File(['x'], 'notes.txt', { type: 'text/plain' }));
    expect(el.textContent).toContain('Please choose a PDF file');

    const big = pdf();
    Object.defineProperty(big, 'size', { value: MAX_UPLOAD_BYTES + 1 });
    pick(fixture, big);
    expect(el.textContent).toContain('larger than the 50 MB upload limit');

    pick(fixture, null);
    expect(el.querySelector('.alert--error')).toBeNull();

    pick(fixture, new File(['%PDF'], 'REPORT.PDF', { type: '' }));
    expect(el.querySelector('.dropzone__file')?.textContent).toBe('REPORT.PDF');
    expect(submitButton(el).disabled).toBe(false);
  });

  it('rejects an invalid ticker before uploading', () => {
    const { fixture, el } = create();
    pick(fixture, pdf());
    setField(fixture, 'ticker', 'FPT VNM');
    expect(el.textContent).toContain('Use 1–15 letters, digits');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectNone('/api/v1/documents');
  });

  it('uploads the file with trimmed metadata, reports progress and resets after success', () => {
    const { fixture, el, uploaded } = create();
    const zone = el.querySelector('.dropzone') as HTMLElement;
    const over = new Event('dragover', { cancelable: true });
    zone.dispatchEvent(over);
    fixture.detectChanges();
    expect(over.defaultPrevented).toBe(true);
    expect(zone.classList).toContain('dropzone--active');
    const drop = new Event('drop', { cancelable: true });
    Object.defineProperty(drop, 'dataTransfer', { value: { files: [pdf('ssi-fpt.pdf')] } });
    zone.dispatchEvent(drop);
    fixture.detectChanges();
    expect(zone.classList).not.toContain('dropzone--active');

    setField(fixture, 'brokerageCompany', ' SSI Research ');
    setField(fixture, 'reportType', 'STOCK_ANALYSIS');
    setField(fixture, 'ticker', ' fpt ');
    setField(fixture, 'publishedOn', '2026-10-20');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    const request = http.expectOne({ method: 'POST', url: '/api/v1/documents' });
    const body = request.request.body as FormData;
    expect(body.get('brokerageCompany')).toBe('SSI Research');
    expect(body.get('reportType')).toBe('STOCK_ANALYSIS');
    expect(body.get('ticker')).toBe('fpt');
    expect(body.get('publishedOn')).toBe('2026-10-20');
    expect(submitButton(el).disabled).toBe(true);

    request.event({ type: HttpEventType.UploadProgress, loaded: 1, total: 4 });
    fixture.detectChanges();
    expect(submitButton(el).textContent).toContain('Uploading… 25%');

    request.flush(researchDocument());
    fixture.detectChanges();
    expect(uploaded.map((d) => d.id)).toEqual(['d1']);
    expect(el.querySelector('.dropzone__file')).toBeNull();
    expect((el.querySelector('[formControlName="ticker"]') as HTMLInputElement).value).toBe('');
  });

  it('omits empty metadata and shows the server error when the upload fails', () => {
    const { fixture, el, uploaded } = create();
    pick(fixture, pdf());
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const request = http.expectOne('/api/v1/documents');
    const body = request.request.body as FormData;
    expect([...body.keys()]).toEqual(['file']);
    request.flush({ code: 'DUPLICATE_DOCUMENT', detail: 'This PDF is already in the library.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.textContent).toContain('This document has already been uploaded.');
    expect(uploaded).toEqual([]);

    (el.querySelector('.alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')).toBeNull();
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Clear') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(submitButton(el).disabled).toBe(true);
  });
});
