import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { SUMMARY } from '../../testing/journal-fixtures';
import { DecisionList } from './decision-list';

describe('DecisionList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function create() {
    const fixture = TestBed.createComponent(DecisionList);
    fixture.detectChanges();
    http.expectOne('/api/v1/portfolios').flush([{ id: 'p1', name: 'Danh mục chính' }]);
    return fixture;
  }

  it('lists decisions with type, ticker, portfolio and status', () => {
    const fixture = create();
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({ content: [SUMMARY], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('Mua thêm FPT');
    expect(text).toContain('Buy');
    expect(text).toContain('Danh mục chính');
    expect(text).toContain('Decided');
    expect(fixture.nativeElement.querySelector('a[href="/journal/d1"]')).not.toBeNull();
  });

  it('filters by ticker and status', async () => {
    const fixture = create();
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.textContent).toContain('No decisions recorded');

    const ticker: HTMLInputElement = fixture.nativeElement.querySelector('input[name="ticker"]');
    ticker.value = 'fpt';
    ticker.dispatchEvent(new Event('input'));
    const status: HTMLSelectElement = fixture.nativeElement.querySelector('select[name="status"]');
    status.value = status.options[2].value;
    status.dispatchEvent(new Event('change'));
    http.expectOne('/api/v1/decisions?page=0&size=20&ticker=fpt&status=DECIDED').flush({
      content: [SUMMARY], page: 0, size: 20, totalElements: 1, totalPages: 1,
    });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Mua thêm FPT');
  });

  it('shows an error when the journal cannot be loaded', () => {
    const fixture = create();
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({ detail: 'down' }, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')).not.toBeNull();
  });
  it('filters by portfolio and type, clears the filters, pages and marks watchlist and deleted portfolios', async () => {
    const fixture = create();
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({
      content: [
        { ...SUMMARY, id: 'd2', portfolioId: null, portfolioName: null, symbol: null, reviewDate: null },
        { ...SUMMARY, id: 'd3', portfolioId: null, portfolioName: 'Danh mục cũ' },
      ],
      page: 0, size: 20, totalElements: 30, totalPages: 2,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const first = el.querySelector('[data-decision="d2"]') as HTMLElement;
    expect(first.textContent).toContain('Watchlist');
    expect(first.textContent).toContain('—');
    expect(el.querySelector('[data-decision="d3"]')?.textContent).toContain('(deleted)');

    const select = (name: string, value: string) => {
      const field = el.querySelector(`select[name="${name}"]`) as HTMLSelectElement;
      field.value = value;
      field.dispatchEvent(new Event('change'));
    };
    select('portfolioId', 'p1');
    http.expectOne('/api/v1/decisions?page=0&size=20&portfolioId=p1').flush({ content: [SUMMARY], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    select('type', 'SELL');
    http.expectOne('/api/v1/decisions?page=0&size=20&portfolioId=p1&type=SELL').flush({ content: [SUMMARY], page: 0, size: 20, totalElements: 30, totalPages: 2 });
    fixture.detectChanges();

    ([...el.querySelectorAll('app-pager button')].find((b) => b.textContent?.includes('Next')) as HTMLButtonElement).click();
    http.expectOne('/api/v1/decisions?page=1&size=20&portfolioId=p1&type=SELL').flush({ content: [SUMMARY], page: 1, size: 20, totalElements: 30, totalPages: 2 });

    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Clear') as HTMLButtonElement).click();
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({ content: [SUMMARY], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    await fixture.whenStable();
    expect((el.querySelector('select[name="type"]') as HTMLSelectElement).value).toBe('');

    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({}, { status: 500, statusText: 'Error' });
  });

  it('still loads the journal when the portfolio list fails', () => {
    const fixture = TestBed.createComponent(DecisionList);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading decisions');
    http.expectOne('/api/v1/portfolios').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne('/api/v1/decisions?page=0&size=20').flush({ content: [SUMMARY], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('select[name="portfolioId"] option').length).toBe(1);
    expect(fixture.nativeElement.textContent).toContain('Mua thêm FPT');
  });
});
