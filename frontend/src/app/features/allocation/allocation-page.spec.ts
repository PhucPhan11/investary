import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { allocationOverview, emptyAllocationOverview } from '../../testing/allocation-fixtures';
import { AllocationPage } from './allocation-page';

describe('AllocationPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function start() {
    const fixture = TestBed.createComponent(AllocationPage);
    fixture.detectChanges();
    return fixture;
  }

  function text(fixture: { nativeElement: HTMLElement }): string {
    return (fixture.nativeElement.textContent ?? '').replace(/\s+/g, ' ');
  }

  it('shows the latest split as a bar with its stance, index line and source', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/allocations' && r.params.get('brokerage') === 'TCBS').flush(allocationOverview());
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    const latest = el.querySelector('[data-testid="allocation-latest"]') as HTMLElement;
    expect(latest.textContent).toContain('GIẢM TỶ TRỌNG CỔ PHIẾU');
    expect(latest.querySelector('[data-testid="latest-stock"]')?.textContent).toContain('40–50%');
    expect(latest.querySelector('[data-testid="latest-cash"]')?.textContent).toContain('50–60%');
    expect(latest.textContent?.replace(/\s+/g, ' ')).toContain('VN-Index 1,250.40 (-1.25% week) · RSI(14) 38.5');
    const bar = latest.querySelector('.split-bar') as HTMLElement;
    expect((bar.querySelector('.split-bar__stock') as HTMLElement).style.width).toBe('40%');
    expect((bar.querySelector('.split-bar__range') as HTMLElement).style.width).toBe('10%');
    expect((bar.querySelector('.split-bar__cash') as HTMLElement).style.width).toBe('50%');
    expect(bar.getAttribute('aria-label')).toBe('Stocks 40–50%, cash 50–60%');
    expect(latest.querySelector('a[href="/documents/d2"]')).not.toBeNull();
    expect(text(fixture)).toContain("not Investary's advice");
  });

  it('labels each week by where its range comes from', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(allocationOverview());
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    const report = el.querySelector('[data-testid="week-2025-01-03"]') as HTMLElement;
    expect(report.textContent).toContain('Weekly report');
    expect(report.textContent).toContain('Chart differs');
    expect(report.querySelector('a[href="/documents/d1"]')).not.toBeNull();
    const chart = el.querySelector('[data-testid="week-2024-12-27"]') as HTMLElement;
    expect(chart.textContent?.replace(/\s+/g, ' ')).toContain('From the chart in the report of 10/01');
    expect(chart.textContent).toContain('50–60% / 40–50%');
    expect(el.querySelectorAll('tbody tr').length).toBe(3);
  });

  it('shows an empty state and rescans the library', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(emptyAllocationOverview());
    fixture.detectChanges();
    expect(text(fixture)).toContain('No allocation reports yet');

    (fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement).click();
    const rescan = http.expectOne('/api/v1/allocations/rescan');
    expect(rescan.request.method).toBe('POST');
    rescan.flush({ scanned: 12, found: 2, unparsed: 1 });
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(allocationOverview());
    fixture.detectChanges();

    expect(text(fixture)).toContain('Scanned 12 document(s): 2 allocation report(s) found.');
    expect(text(fixture)).toContain('1 report(s) could not be read safely');
    expect(fixture.nativeElement.querySelector('[data-testid="allocation-latest"]')).not.toBeNull();
  });

  it('shows an error when loading fails', () => {
    const fixture = start();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush({}, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')).not.toBeNull();
  });
  it('shows a rising week, omits missing figures and reports a failed rescan', () => {
    const fixture = start();
    const overview = allocationOverview();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush({
      ...overview,
      latest: { ...overview.latest!, stance: null, summary: null, vnindexWeekPct: 0.8, rsi14: null },
    });
    fixture.detectChanges();
    const latest = fixture.nativeElement.querySelector('[data-testid="allocation-latest"]') as HTMLElement;
    expect(latest.textContent?.replace(/\s+/g, ' ')).toContain('(+0.80% week)');
    expect(latest.textContent).not.toContain('RSI');
    expect(latest.querySelector('.allocation-latest__stance')).toBeNull();
    expect(latest.querySelector('.allocation-latest__summary')).toBeNull();

    const button = fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement;
    button.click();
    fixture.detectChanges();
    expect(button.textContent).toContain('Scanning');
    http.expectOne({ method: 'POST', url: '/api/v1/allocations/rescan' }).flush({ code: 'LOCAL_ONLY' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toContain('only be changed from this computer');
    (fixture.nativeElement.querySelector('.alert--error .alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')).toBeNull();
  });

  it('hides the index line without a close and dismisses a clean rescan result', () => {
    const fixture = start();
    const overview = allocationOverview();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush({ ...overview, latest: { ...overview.latest!, vnindexClose: null } });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.allocation-latest__index')).toBeNull();

    (fixture.nativeElement.querySelector('.page-header button') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/allocations/rescan' }).flush({ scanned: 3, found: 2, unparsed: 0 });
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(overview);
    fixture.detectChanges();
    const success = fixture.nativeElement.querySelector('.alert--success') as HTMLElement;
    expect(success.textContent).toContain('Scanned 3 document(s): 2 allocation report(s) found.');
    expect(success.textContent).not.toContain('could not be read');
    (success.querySelector('.alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--success')).toBeNull();
  });
});
