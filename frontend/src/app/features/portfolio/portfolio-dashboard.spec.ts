import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Allocation, Holding, Portfolio, PortfolioSummary, Transaction } from '../../core/models/portfolio.model';
import { PortfolioDashboard } from './portfolio-dashboard';

const portfolio: Portfolio = {
  id: 'p1',
  name: 'Danh mục thử',
  description: null,
  baseCurrency: 'VND',
  transactionCount: 2,
  createdAt: '2026-10-01T00:00:00Z',
  updatedAt: '2026-10-01T00:00:00Z',
};

function summary(overrides: Partial<PortfolioSummary>): PortfolioSummary {
  return {
    portfolioId: 'p1',
    name: 'Danh mục thử',
    currency: 'VND',
    openHoldings: 2,
    closedPositions: 0,
    transactionCount: 2,
    totalCostBasis: 30000000,
    realizedPnl: 0,
    valuationStatus: 'UNAVAILABLE',
    pricedHoldings: 0,
    stalePricedHoldings: 0,
    pricedCostBasis: 0,
    pricedMarketValue: null,
    pricedUnrealizedPnl: null,
    pricedCoveragePct: null,
    totalMarketValue: null,
    unrealizedPnl: null,
    unrealizedPnlPct: null,
    valuationDate: '2026-10-30',
    oldestPriceAsOf: null,
    priceStaleAfterDays: 7,
    limitations: ['Giá vốn bình quân gia quyền.'],
    ...overrides,
  };
}

function holding(symbol: string, priced: boolean): Holding {
  return {
    instrumentId: symbol,
    symbol,
    name: symbol,
    instrumentType: 'STOCK',
    exchange: 'HOSE',
    quantity: 100,
    averageCost: 100000,
    costBasis: 10000000,
    realizedPnl: 0,
    firstTradeDate: '2026-09-01',
    lastTradeDate: '2026-09-01',
    costWeightPct: 50,
    valuationStatus: priced ? 'AVAILABLE' : 'UNAVAILABLE',
    latestPrice: priced ? 110000 : null,
    priceAsOf: priced ? '2026-10-29' : null,
    priceSource: priced ? 'Bảng giá' : null,
    priceAgeDays: priced ? 1 : null,
    marketValue: priced ? 11000000 : null,
    unrealizedPnl: priced ? 1000000 : null,
    unrealizedPnlPct: priced ? 10 : null,
    marketWeightPct: null,
  };
}

const allocation: Allocation = {
  portfolioId: 'p1',
  currency: 'VND',
  valuationStatus: 'PARTIAL',
  costBasis: {
    basis: 'COST_BASIS',
    total: 20000000,
    byInstrument: [
      { key: 'FPT', label: 'FPT', value: 10000000, weightPct: 50 },
      { key: 'SCS', label: 'SCS', value: 10000000, weightPct: 50 },
    ],
    byInstrumentType: [{ key: 'STOCK', label: 'STOCK', value: 20000000, weightPct: 100 }],
  },
  marketValue: null,
  marketValueUnavailableReason: 'Chưa có giá cho 1/2 mã.',
  limitations: [],
};

describe('PortfolioDashboard', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PortfolioDashboard],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function flushLoad(s: PortfolioSummary, holdings: Holding[], transactions: Transaction[] = [], alloc: Allocation = allocation, p: Portfolio = portfolio): void {
    http.expectOne('/api/v1/portfolios/p1').flush(p);
    http.expectOne('/api/v1/portfolios/p1/summary').flush(s);
    http.expectOne('/api/v1/portfolios/p1/holdings').flush(holdings);
    http.expectOne('/api/v1/portfolios/p1/allocation').flush(alloc);
    http.expectOne((r) => r.url === '/api/v1/portfolios/p1/transactions').flush({ content: transactions, page: 0, size: 50, totalElements: transactions.length, totalPages: 1 });
    http.expectOne('/api/v1/instruments').flush([]);
  }

  function renderFixture(s: PortfolioSummary, holdings: Holding[], transactions: Transaction[] = [], alloc: Allocation = allocation, p: Portfolio = portfolio) {
    const fixture = TestBed.createComponent(PortfolioDashboard);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    flushLoad(s, holdings, transactions, alloc, p);
    fixture.detectChanges();
    http.expectOne('/api/v1/intelligence/portfolios/p1/impact-assessments').flush([]);
    fixture.detectChanges();
    return fixture;
  }

  function render(s: PortfolioSummary, holdings: Holding[]) {
    return renderFixture(s, holdings).nativeElement as HTMLElement;
  }

  it('never shows a market value or unrealized P&L without prices', () => {
    const el = render(summary({}), [holding('FPT', false), holding('SCS', false)]);

    expect(el.querySelector('[data-testid="market-value-unavailable"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="pnl-unavailable"]')).not.toBeNull();
    expect(el.textContent).toContain('No prices');
    expect(el.textContent).toContain('No price');
    expect(el.querySelector('[data-testid="market-allocation-unavailable"]')!.textContent).toContain('1/2');
    expect(el.textContent).toContain('Allocation by cost basis');
  });

  it('labels a partial valuation and shows the priced subset separately', () => {
    const el = render(
      summary({ valuationStatus: 'PARTIAL', pricedHoldings: 1, pricedMarketValue: 11000000, pricedCoveragePct: 50 }),
      [holding('FPT', true), holding('SCS', false)],
    );

    expect(el.textContent).toContain('Partially valued');
    expect(el.textContent).toContain('Priced holdings only');
    expect(el.querySelector('[data-testid="pnl-unavailable"]')).not.toBeNull();
    expect(el.textContent).toContain('11,000,000');
  });

  it('shows totals when every holding is priced', () => {
    const el = render(
      summary({ valuationStatus: 'AVAILABLE', pricedHoldings: 2, totalMarketValue: 22000000, unrealizedPnl: 2000000, unrealizedPnlPct: 10 }),
      [holding('FPT', true), holding('SCS', true)],
    );

    expect(el.textContent).toContain('22,000,000');
    expect(el.querySelector('.pnl--gain')).not.toBeNull();
    expect(el.querySelector('[data-testid="market-value-unavailable"]')).toBeNull();
  });
  function trade(id: string, type: Transaction['type'], notes: string | null = null): Transaction {
    return {
      id, portfolioId: 'p1', instrumentId: 'FPT', symbol: 'FPT', instrumentName: 'FPT', type, tradeDate: '2026-09-01', quantity: 100,
      price: 100000, fees: 1500, taxes: 0, grossAmount: 10000000, notes, createdAt: '2026-09-01T02:00:00Z',
    } as Transaction;
  }

  function button(el: HTMLElement, text: string, index = 0): HTMLButtonElement {
    return [...el.querySelectorAll('button')].filter((b) => b.textContent?.trim() === text)[index] as HTMLButtonElement;
  }

  function setValue(el: HTMLElement, selector: string, value: string): void {
    const input = el.querySelector(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('shows a load error without the portfolio', () => {
    const fixture = TestBed.createComponent(PortfolioDashboard);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading portfolio');
    const others = ['summary', 'holdings', 'allocation'].map((path) => http.expectOne(`/api/v1/portfolios/p1/${path}`));
    others.push(http.expectOne((r) => r.url === '/api/v1/portfolios/p1/transactions'), http.expectOne('/api/v1/instruments'));
    http.expectOne('/api/v1/portfolios/p1').flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    expect(el.querySelector('h1')).toBeNull();
    expect(others.every((r) => r.cancelled)).toBe(true);
  });

  it('shows stale prices, losses, market allocation and labelled transactions', () => {
    const stale = { ...holding('FPT', true), valuationStatus: 'STALE' as const, priceAgeDays: 12, unrealizedPnl: -500000, unrealizedPnlPct: -5 };
    const fixture = renderFixture(
      summary({ valuationStatus: 'STALE', totalMarketValue: 9500000, unrealizedPnl: -500000, unrealizedPnlPct: -5, realizedPnl: 0 }),
      [stale],
      [trade('t1', 'OPENING_POSITION', 'Chuyển từ tài khoản cũ'), trade('t2', 'SELL'), trade('t3', 'BUY')],
      {
        ...allocation,
        costBasis: { ...allocation.costBasis, byInstrument: [] },
        marketValue: { basis: 'MARKET_VALUE', total: 9500000, byInstrument: [{ key: 'FPT', label: 'FPT', value: 9500000, weightPct: 100 }], byInstrumentType: [] },
      },
      { ...portfolio, description: 'Danh mục dài hạn' },
    );
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Danh mục dài hạn');
    expect(el.textContent).toContain('Prices stale');
    expect(el.textContent).toContain('12 days old');
    expect(el.querySelectorAll('.pnl--loss').length).toBeGreaterThan(0);
    expect(el.textContent).toContain('No open holdings.');
    expect(el.textContent).toContain('From your manual price observations');
    expect(el.querySelector('[data-testid="market-allocation-unavailable"]')).toBeNull();
    const types = [...el.querySelectorAll('[aria-label="Transactions"] tbody tr')].map((r) => r.children[1].textContent?.trim());
    expect(types).toEqual(['Opening position', 'Sell', 'Buy']);
    expect(el.textContent).toContain('Chuyển từ tài khoản cũ');
  });

  it('saves a manual price only when it is complete and reloads the figures', async () => {
    const fixture = renderFixture(summary({}), [holding('FPT', false)]);
    const el = fixture.nativeElement as HTMLElement;
    button(el, 'Add price').click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.textContent).toContain('Manual price for FPT');
    expect(button(el, 'Save price').disabled).toBe(true);

    setValue(el, 'input[name="price"]', '120000');
    setValue(el, 'input[name="source"]', '   ');
    fixture.detectChanges();
    expect(button(el, 'Save price').disabled).toBe(true);
    (el.querySelector('form.subform') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectNone((r) => r.url.endsWith('/prices'));

    setValue(el, 'input[name="source"]', ' Bảng giá HOSE ');
    setValue(el, 'input[name="note"]', '  ');
    fixture.detectChanges();
    (el.querySelector('form.subform') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const failed = http.expectOne({ method: 'POST', url: '/api/v1/instruments/FPT/prices' });
    expect(failed.request.body).toEqual(expect.objectContaining({ price: 120000, source: 'Bảng giá HOSE', note: null }));
    failed.flush({}, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('save the price');

    (el.querySelector('form.subform') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: '/api/v1/instruments/FPT/prices' }).flush({});
    flushLoad(summary({}), [holding('FPT', true)]);
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('Price for FPT saved');
    expect(el.querySelector('form.subform')).toBeNull();

    button(el, 'Add price').click();
    fixture.detectChanges();
    button(el, 'Cancel').click();
    fixture.detectChanges();
    expect(el.querySelector('form.subform')).toBeNull();
  });

  it('deletes a transaction after confirmation and refreshes holdings and assessments', () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const fixture = renderFixture(summary({}), [holding('FPT', false)], [trade('t1', 'BUY')]);
    const el = fixture.nativeElement as HTMLElement;
    const remove = () => el.querySelector('[aria-label="Transactions"] button.btn--danger') as HTMLButtonElement;

    remove().click();
    expect(confirm.mock.calls[0][0]).toContain('Buy of 100 FPT on 2026-09-01');
    http.expectNone({ method: 'DELETE' });

    confirm.mockReturnValue(true);
    remove().click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/portfolios/p1/transactions/t1' }).flush({}, { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();

    remove().click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/portfolios/p1/transactions/t1' }).flush(null);
    flushLoad(summary({}), [], []);
    fixture.detectChanges();
    http.expectOne('/api/v1/intelligence/portfolios/p1/impact-assessments').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('Transaction deleted');
    expect(el.textContent).toContain('No transactions yet');
    confirm.mockRestore();
  });

  it('edits a transaction in the form and reloads after it is saved', async () => {
    const fixture = renderFixture(summary({}), [holding('FPT', false)], [trade('t1', 'BUY', 'Mua đợt 1')]);
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('[aria-label="Transactions"] button.btn--ghost') as HTMLButtonElement).click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect((el.querySelector('app-transaction-form textarea, app-transaction-form input[name="notes"]') as HTMLInputElement).value).toBe('Mua đợt 1');

    (el.querySelector('app-transaction-form form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'PUT', url: '/api/v1/portfolios/p1/transactions/t1' }).flush(trade('t1', 'BUY', 'Mua đợt 1'));
    flushLoad(summary({}), [holding('FPT', false)], [trade('t1', 'BUY', 'Mua đợt 1')]);
    fixture.detectChanges();
    http.expectOne('/api/v1/intelligence/portfolios/p1/impact-assessments').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')?.textContent).toContain('Transaction saved');
  });
});
