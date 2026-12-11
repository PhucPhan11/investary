import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { EmailDetail } from '../../core/models/email.model';
import { EmailImportPanel, MAX_EML_BYTES } from './email-import-panel';

describe('EmailImportPanel', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(EmailImportPanel);
    const imported: EmailDetail[] = [];
    fixture.componentInstance.imported.subscribe((e) => imported.push(e));
    fixture.detectChanges();
    return { fixture, imported, el: fixture.nativeElement as HTMLElement };
  }

  function pick(fixture: { nativeElement: HTMLElement; detectChanges(): void }, file: File | null): void {
    const input = fixture.nativeElement.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: file ? [file] : [], configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  function drop(fixture: { nativeElement: HTMLElement; detectChanges(): void }, file: File): void {
    const zone = fixture.nativeElement.querySelector('.dropzone') as HTMLElement;
    zone.dispatchEvent(new Event('dragover'));
    fixture.detectChanges();
    expect(zone.classList).toContain('dropzone--active');
    const event = new Event('drop') as Event & { dataTransfer: { files: File[] } };
    Object.defineProperty(event, 'dataTransfer', { value: { files: [file] } });
    zone.dispatchEvent(event);
    fixture.detectChanges();
  }

  function importButton(el: HTMLElement): HTMLButtonElement {
    return [...el.querySelectorAll('button')].find((b) => b.classList.contains('btn--primary')) as HTMLButtonElement;
  }

  const eml = (name = 'ban-tin.eml', size = 10) => new File(['x'.repeat(size)], name, { type: '' });

  it('rejects files that are not .eml and files over the size limit', () => {
    const { fixture, el } = create();
    expect(importButton(el).disabled).toBe(true);

    pick(fixture, new File(['%PDF'], 'report.pdf', { type: 'application/pdf' }));
    expect(el.textContent).toContain('Please choose an .eml file');
    expect(importButton(el).disabled).toBe(true);

    const huge = eml();
    Object.defineProperty(huge, 'size', { value: MAX_EML_BYTES + 1 });
    pick(fixture, huge);
    expect(el.textContent).toContain('larger than the 25 MB import limit');

    pick(fixture, null);
    expect(el.querySelector('.alert--error')).toBeNull();

    pick(fixture, new File(['x'], 'NO-EXTENSION', { type: 'message/rfc822' }));
    expect(el.querySelector('.dropzone__file')?.textContent).toBe('NO-EXTENSION');
    expect(importButton(el).disabled).toBe(false);
  });

  it('uploads with progress, then emits the imported email and clears the selection', () => {
    const { fixture, imported, el } = create();
    drop(fixture, eml('Ban-Tin.EML'));
    expect(el.querySelector('.dropzone--active')).toBeNull();
    expect(el.querySelector('.dropzone__file')?.textContent).toBe('Ban-Tin.EML');

    importButton(el).click();
    fixture.detectChanges();
    const request = http.expectOne('/api/v1/emails/import');
    expect((request.request.body as FormData).get('file')).toBeInstanceOf(File);
    expect(importButton(el).disabled).toBe(true);

    request.event({ type: HttpEventType.UploadProgress, loaded: 5, total: 10 });
    fixture.detectChanges();
    expect(importButton(el).textContent).toContain('Uploading… 50%');
    expect(el.querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe('50');

    request.event({ type: HttpEventType.UploadProgress, loaded: 10, total: 10 });
    fixture.detectChanges();
    expect(importButton(el).textContent).toContain('Parsing');

    request.flush({ id: 'e1', subject: 'Bản tin' });
    fixture.detectChanges();
    expect(imported.map((e) => e.id)).toEqual(['e1']);
    expect(el.querySelector('.dropzone__file')).toBeNull();
    expect(el.querySelector('[role="progressbar"]')).toBeNull();
  });

  it('links to the existing email when the file was already imported', () => {
    const { fixture, imported, el } = create();
    pick(fixture, eml());
    importButton(el).click();
    http.expectOne('/api/v1/emails/import').flush(
      { code: 'EMAIL_DUPLICATE', detail: 'This email was already imported.', existingEmailId: 'e7' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.textContent).toContain('already imported');
    expect(el.querySelector('a[href="/emails/e7"]')).not.toBeNull();
    expect(imported).toEqual([]);
    expect(importButton(el).disabled).toBe(false);

    (el.querySelector('.alert button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')).toBeNull();

    const clear = [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Clear') as HTMLButtonElement;
    clear.click();
    fixture.detectChanges();
    expect(el.querySelector('.dropzone__file')).toBeNull();
    expect(importButton(el).disabled).toBe(true);
  });

  it('shows a generic error without a link when the import fails for another reason', () => {
    const { fixture, el } = create();
    pick(fixture, eml());
    importButton(el).click();
    http.expectOne('/api/v1/emails/import').error(new ProgressEvent('error'));
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(el.querySelector('a[href^="/emails/"]')).toBeNull();
  });
});
