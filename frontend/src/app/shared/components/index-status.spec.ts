import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { KnowledgeJob } from '../../core/models/knowledge.model';
import { IndexStatus } from './index-status';

function job(status: KnowledgeJob['status'], changes: Partial<KnowledgeJob> = {}): KnowledgeJob {
  return {
    id: status === 'NOT_INDEXED' ? null : 'k1',
    sourceType: 'DOCUMENT',
    sourceId: 'd1',
    status,
    statusReason: null,
    indexVersion: 'v1',
    currentVersion: true,
    chunkCount: 0,
    pageCount: null,
    attempts: 0,
    maxAttempts: 3,
    lastError: null,
    requestedAt: null,
    startedAt: null,
    completedAt: null,
    nextAttemptAt: null,
    ...changes,
  };
}

describe('IndexStatus', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [IndexStatus],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function render() {
    const fixture = TestBed.createComponent(IndexStatus);
    fixture.componentRef.setInput('sourceType', 'DOCUMENT');
    fixture.componentRef.setInput('sourceId', 'd1');
    fixture.detectChanges();
    return fixture;
  }

  it('retries a failed source and polls until it is indexed', () => {
    const fixture = render();
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('FAILED', { attempts: 3, lastError: 'Provider offline' }));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Provider offline');

    el.querySelector<HTMLButtonElement>('button')!.click();
    expect(el.querySelector('button')!.textContent?.trim()).toBe('Retry');
    http.expectOne('/api/v1/knowledge/index/documents/d1').flush(job('PENDING'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Queued');

    vi.advanceTimersByTime(3000);
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('INDEXED', { chunkCount: 5, pageCount: 2 }));
    fixture.detectChanges();
    expect(el.textContent).toMatch(/5 searchable passages\s+from 2 pages/);

    vi.advanceTimersByTime(10000);
    http.expectNone('/api/v1/knowledge/documents/d1');
  });

  it('explains scanned PDFs', () => {
    const fixture = render();
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('SKIPPED', { statusReason: 'OCR_REQUIRED' }));
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('OCR is not supported yet');
  });
  it('indexes a source that is not in the knowledge base and reports a refused request', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Loading index status');
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('NOT_INDEXED'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Not in the knowledge base yet.');

    const button = el.querySelector('button') as HTMLButtonElement;
    expect(button.textContent?.trim()).toBe('Index now');
    button.click();
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
    http.expectOne({ method: 'POST', url: '/api/v1/knowledge/index/documents/d1' }).flush({ code: 'AI_NOT_CONFIGURED' }, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    expect(el.querySelector('.link-error')?.textContent).toBeTruthy();
    expect(button.disabled).toBe(false);
  });

  it('flags an index built with an older configuration and reindexes it', () => {
    const fixture = render();
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('INDEXED', { chunkCount: 1, currentVersion: false, completedAt: '2026-11-01T02:00:00Z', lastError: 'old error' }));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('1 searchable passage');
    expect(el.textContent).toContain('indexed');
    expect(el.textContent).toContain('older configuration');
    expect(el.textContent).not.toContain('old error');
    (el.querySelector('button') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/knowledge/index/documents/d1' }).flush(job('PROCESSING'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Extracting text and creating embeddings');
    fixture.destroy();
    vi.advanceTimersByTime(10_000);
    http.expectNone('/api/v1/knowledge/documents/d1');
  });

  it('explains a skipped source without a known reason and offers a reindex', () => {
    const fixture = render();
    http.expectOne('/api/v1/knowledge/documents/d1').flush(job('SKIPPED', { statusReason: null }));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Nothing to index.');
    expect(el.querySelector('button')?.textContent?.trim()).toBe('Reindex');
  });

  it('shows a load error for an email source', () => {
    const fixture = TestBed.createComponent(IndexStatus);
    fixture.componentRef.setInput('sourceType', 'EMAIL');
    fixture.componentRef.setInput('sourceId', 'e1');
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/emails/e1').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.link-error')?.textContent).toContain('load the index status');
    expect(el.textContent).not.toContain('Loading index status');
  });
});
