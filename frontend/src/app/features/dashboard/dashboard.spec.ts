import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { allocationOverview, emptyAllocationOverview } from '../../testing/allocation-fixtures';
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
});
