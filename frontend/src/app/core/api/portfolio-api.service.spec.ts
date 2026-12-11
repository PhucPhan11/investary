import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { InstrumentApiService, PortfolioApiService } from './portfolio-api.service';

describe('PortfolioApiService and InstrumentApiService', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('updates and deletes a portfolio with an encoded id', () => {
    const api = TestBed.inject(PortfolioApiService);
    const request = { name: 'Dài hạn', baseCurrency: 'VND', description: null };
    api.update('p/1', request).subscribe();
    const put = http.expectOne('/api/v1/portfolios/p%2F1');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual(request);
    put.flush({});

    api.delete('p1').subscribe();
    expect(http.expectOne('/api/v1/portfolios/p1').request.method).toBe('DELETE');
  });

  it('lists instruments with a trimmed search and manages manual prices', () => {
    const api = TestBed.inject(InstrumentApiService);
    api.list('  fpt ').subscribe();
    expect(http.expectOne('/api/v1/instruments?q=fpt').request.method).toBe('GET');
    api.list('   ').subscribe();
    http.expectOne('/api/v1/instruments').flush([]);

    api.prices('i1').subscribe();
    http.expectOne({ method: 'GET', url: '/api/v1/instruments/i1/prices' }).flush([]);
    api.deletePrice('i1', 'pr 1').subscribe();
    http.expectOne({ method: 'DELETE', url: '/api/v1/instruments/i1/prices/pr%201' }).flush(null);
  });
});
