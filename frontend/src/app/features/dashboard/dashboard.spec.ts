import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { allocationOverview, emptyAllocationOverview } from '../../testing/allocation-fixtures';
import { page, researchDocument } from '../../testing/document-fixtures';
import { Dashboard } from './dashboard';

describe('Dashboard', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function start(allocation: object | null) {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    const request = http.expectOne((r) => r.url === '/api/v1/allocations');
    if (allocation) {
      request.flush(allocation);
    } else {
      request.flush({}, { status: 500, statusText: 'Server Error' });
    }
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
    http.expectOne((r) => r.url === '/api/v1/documents').flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the latest TCBS split with a link to the history', () => {
    const card = start(allocationOverview()).querySelector('[data-testid="dashboard-allocation"]') as HTMLElement;
    expect(card.textContent).toContain('40–50%');
    expect(card.textContent).toContain('50–60%');
    expect(card.textContent?.replace(/\s+/g, ' ')).toContain('Report of 10/01/2025');
    expect(card.querySelector('a[href="/allocation"]')).not.toBeNull();
  });

  it('hides the card when there is no recommendation', () => {
    expect(start(emptyAllocationOverview()).querySelector('[data-testid="dashboard-allocation"]')).toBeNull();
  });

  it('hides the card when loading fails', () => {
    expect(start(null).querySelector('[data-testid="dashboard-allocation"]')).toBeNull();
  });
  it('counts the library: total, recent uploads and distinct brokerages, and lists the five newest', () => {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-testid="total-documents"]')?.textContent?.trim()).toBe('…');
    expect(el.textContent).toContain('Loading documents');
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(emptyAllocationOverview());
    http.expectOne((r) => r.url === '/api/v1/emails').flush({}, { status: 500, statusText: 'Error' });
    const now = Date.now();
    const recent = new Date(now - 24 * 3600 * 1000).toISOString();
    const old = new Date(now - 30 * 24 * 3600 * 1000).toISOString();
    http.expectOne((r) => r.url === '/api/v1/documents').flush(page([
      researchDocument({ id: 'a', uploadedAt: recent, brokerageCompany: 'SSI Research' }),
      researchDocument({ id: 'b', uploadedAt: recent, brokerageCompany: ' ssi research ' }),
      researchDocument({ id: 'c', uploadedAt: old, brokerageCompany: 'TCBS', ticker: null }),
      researchDocument({ id: 'd', uploadedAt: old, brokerageCompany: null }),
      researchDocument({ id: 'e', uploadedAt: old, brokerageCompany: '  ' }),
      researchDocument({ id: 'f', uploadedAt: old, originalFilename: 'sixth.pdf' }),
    ], { totalElements: 42 }));
    fixture.detectChanges();

    const values = [...el.querySelectorAll('.stat-card__value')].map((v) => v.textContent?.trim());
    expect(values).toEqual(['42', '2', '2', '…']);
    const items = el.querySelectorAll('.recent-list__item');
    expect(items.length).toBe(5);
    expect(el.textContent).not.toContain('sixth.pdf');
    expect(items[3].textContent).toContain('Unknown brokerage');
    expect(items[2].querySelector('.tag')).toBeNull();
  });

  it('shows a load error instead of the empty library', () => {
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/v1/allocations').flush(emptyAllocationOverview());
    http.expectOne((r) => r.url === '/api/v1/emails').flush({ content: [], page: 0, size: 1, totalElements: 7, totalPages: 7 });
    http.expectOne((r) => r.url === '/api/v1/documents').flush({}, { status: 0, statusText: 'Unknown Error' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert--error')?.textContent).toContain('Cannot reach the Investary server');
    expect(el.textContent).not.toContain('No research reports yet');
    expect([...el.querySelectorAll('.stat-card__value')].map((v) => v.textContent?.trim())[3]).toBe('7');
  });

  it('shows the stance of the latest recommendation when there is one', () => {
    const overview = allocationOverview();
    const card = start({ ...overview, latest: { ...overview.latest!, stance: 'Thận trọng' } }).querySelector('[data-testid="dashboard-allocation"]') as HTMLElement;
    expect(card.textContent).toContain('Thận trọng ·');
  });
});
