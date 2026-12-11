import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Portfolio } from '../../core/models/portfolio.model';
import { PortfolioList } from './portfolio-list';

const PORTFOLIO: Portfolio = {
  id: 'p1', name: 'Dài hạn', description: null, baseCurrency: 'VND', transactionCount: 4, createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-02T00:00:00Z',
};

describe('PortfolioList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function create(list: Portfolio[] = []) {
    const fixture = TestBed.createComponent(PortfolioList);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading portfolios');
    http.expectOne({ method: 'GET', url: '/api/v1/portfolios' }).flush(list);
    fixture.detectChanges();
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  function setValue(fixture: { nativeElement: HTMLElement; detectChanges(): void }, name: string, value: string): void {
    const input = fixture.nativeElement.querySelector(`input[name="${name}"]`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  const submit = (el: HTMLElement) => (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));

  it('lists portfolios with links to their dashboards', async () => {
    const { el } = await create([PORTFOLIO]);
    const row = el.querySelector('tbody tr') as HTMLElement;
    expect(row.querySelector('a[href="/portfolios/p1"]')?.textContent).toBe('Dài hạn');
    expect(row.textContent).toContain('VND');
    expect(row.textContent).toContain('4');
  });

  it('creates a portfolio with trimmed values and a default currency, then reloads', async () => {
    const { fixture, el } = await create();
    expect(el.textContent).toContain('No portfolios yet');
    const button = el.querySelector('button[type="submit"]') as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    setValue(fixture, 'name', '   ');
    submit(el);
    http.expectNone({ method: 'POST' });

    setValue(fixture, 'name', ' Lướt sóng ');
    setValue(fixture, 'currency', ' ');
    setValue(fixture, 'description', ' Ngắn hạn ');
    submit(el);
    fixture.detectChanges();
    expect(button.textContent).toContain('Creating');
    const request = http.expectOne({ method: 'POST', url: '/api/v1/portfolios' });
    expect(request.request.body).toEqual({ name: 'Lướt sóng', baseCurrency: 'VND', description: 'Ngắn hạn' });
    request.flush({ ...PORTFOLIO, id: 'p2', name: 'Lướt sóng' });
    http.expectOne({ method: 'GET', url: '/api/v1/portfolios' }).flush([PORTFOLIO, { ...PORTFOLIO, id: 'p2', name: 'Lướt sóng' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelectorAll('tbody tr').length).toBe(2);
    expect((el.querySelector('input[name="name"]') as HTMLInputElement).value).toBe('');
  });

  it('reports load and create failures', async () => {
    const fixture = TestBed.createComponent(PortfolioList);
    fixture.detectChanges();
    http.expectOne('/api/v1/portfolios').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert--error')?.textContent).toContain('load portfolios');

    setValue(fixture, 'name', 'Dài hạn');
    submit(el);
    http.expectOne({ method: 'POST', url: '/api/v1/portfolios' }).flush({ detail: 'Name already used' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect((el.querySelector('button[type="submit"]') as HTMLButtonElement).disabled).toBe(false);
  });
});
