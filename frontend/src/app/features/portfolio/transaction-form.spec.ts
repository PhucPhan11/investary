import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Instrument, Transaction } from '../../core/models/portfolio.model';
import { TransactionForm, marketToday } from './transaction-form';

const fpt: Instrument = { id: 'i1', symbol: 'FPT', name: 'FPT', instrumentType: 'STOCK', exchange: 'HOSE', currency: 'VND', aliases: [] };

describe('TransactionForm', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TransactionForm],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render() {
    const fixture = TestBed.createComponent(TransactionForm);
    fixture.componentRef.setInput('portfolioId', 'p1');
    fixture.componentRef.setInput('instruments', [fpt]);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  async function fill(fixture: Awaited<ReturnType<typeof render>>, values: Record<string, string>) {
    const el = fixture.nativeElement as HTMLElement;
    for (const [name, value] of Object.entries(values)) {
      const input = el.querySelector<HTMLInputElement | HTMLSelectElement>(`[name="${name}"]`)!;
      input.value = value;
      input.dispatchEvent(new Event(input.tagName === 'SELECT' ? 'change' : 'input'));
    }
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('reports invalid input and keeps submit disabled', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    await fill(fixture, { instrumentId: 'i1', quantity: '0', price: '-5', tradeDate: '2999-01-01' });

    const problems = el.querySelector('.form-problems')!.textContent!;
    expect(problems).toContain('Quantity must be greater than 0');
    expect(problems).toContain('Price must be 0 or more');
    expect(problems).toContain('cannot be in the future');
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
  });

  it('submits an opening position and shows the backend error for an oversell', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const saved: unknown[] = [];
    fixture.componentInstance.saved.subscribe((t) => saved.push(t));

    await fill(fixture, { instrumentId: 'i1', type: 'OPENING_POSITION', quantity: '100', price: '95000' });
    expect(el.textContent).toContain('Cost per unit (VND)');
    el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const request = http.expectOne('/api/v1/portfolios/p1/transactions');
    expect(request.request.body).toEqual({
      instrumentId: 'i1',
      type: 'OPENING_POSITION',
      tradeDate: marketToday(),
      quantity: 100,
      price: 95000,
      fees: 0,
      taxes: 0,
      notes: null,
    });
    request.flush({ id: 't1' });
    expect(saved.length).toBe(1);

    await fill(fixture, { instrumentId: 'i1', type: 'SELL', quantity: '500', price: '100000' });
    el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    http.expectOne('/api/v1/portfolios/p1/transactions').flush(
      { code: 'INSUFFICIENT_HOLDINGS', detail: 'Sell of 500 FPT on 2026-10-30 exceeds the 100 held at that date' },
      { status: 422, statusText: 'Unprocessable Content' },
    );
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('exceeds the 100 held');
  });

  it('requires an instrument, a date and non-negative fees', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.form-problems')).toBeNull();
    expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);

    await fill(fixture, { instrumentId: 'i1', quantity: '10', price: '0', fees: '-1', tradeDate: '' });
    const problems = el.querySelector('.form-problems')!.textContent!;
    expect(problems).toContain('Enter the trade date');
    expect(problems).toContain('Fees and taxes cannot be negative');
    expect(problems).not.toContain('Price must be');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectNone('/api/v1/portfolios/p1/transactions');
  });

  it('edits an existing transaction, keeps blank fees as zero and can be cancelled', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const cancelled: unknown[] = [];
    fixture.componentInstance.cancelled.subscribe(() => cancelled.push(true));
    const existing = {
      id: 't9', portfolioId: 'p1', instrumentId: 'i1', symbol: 'FPT', instrumentName: 'FPT', type: 'BUY', tradeDate: '2026-09-01', quantity: 20,
      price: 100000, fees: 150, taxes: 0, grossAmount: 2000000, notes: null, createdAt: '2026-09-01T02:00:00Z',
    } as Transaction;
    fixture.componentRef.setInput('transaction', existing);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).toContain('Edit transaction');
    expect(el.textContent).toContain('Price per unit (VND)');
    expect((el.querySelector('[name="quantity"]') as HTMLInputElement).value).toBe('20');

    await fill(fixture, { fees: '', taxes: '', notes: ' Sửa giá ' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.querySelector('button[type="submit"]')!.textContent).toContain('Saving');
    const request = http.expectOne({ method: 'PUT', url: '/api/v1/portfolios/p1/transactions/t9' });
    expect(request.request.body).toEqual(expect.objectContaining({ fees: 0, taxes: 0, notes: 'Sửa giá', quantity: 20 }));
    request.flush(existing);
    fixture.detectChanges();
    expect(el.querySelector('button[type="submit"]')!.textContent).toContain('Save changes');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Cancel')!.click();
    expect(cancelled.length).toBe(1);
  });

  it('creates a new instrument with its aliases and selects it', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const created: Instrument[] = [];
    fixture.componentInstance.instrumentCreated.subscribe((i) => created.push(i));
    const toggle = () => [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('instrument'))!;
    toggle().click();
    fixture.detectChanges();
    await fixture.whenStable();
    const create = () => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Create instrument') as HTMLButtonElement;
    expect(create().disabled).toBe(true);

    await fill(fixture, { newSymbol: ' e1vfvn30 ', newName: ' Quỹ ETF VN30 ', newType: 'ETF', newAliases: 'VN30 ETF, , E1VF ' });
    create().click();
    const failed = http.expectOne({ method: 'POST', url: '/api/v1/instruments' });
    expect(failed.request.body).toEqual({ symbol: 'e1vfvn30', name: 'Quỹ ETF VN30', instrumentType: 'ETF', currency: 'VND', aliases: ['VN30 ETF', 'E1VF'] });
    failed.flush({ detail: 'Symbol already exists' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toBeTruthy();

    create().click();
    const etf = { ...fpt, id: 'i2', symbol: 'E1VFVN30', instrumentType: 'ETF' as const };
    http.expectOne({ method: 'POST', url: '/api/v1/instruments' }).flush(etf);
    fixture.componentRef.setInput('instruments', [fpt, etf]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(created).toEqual([etf]);
    expect(el.querySelector('fieldset.subform')).toBeNull();
    expect((el.querySelector('[name="instrumentId"]') as HTMLSelectElement).value).toBe('i2');
  });

  it('formats the market date in Asia/Ho_Chi_Minh', () => {
    expect(marketToday(new Date('2026-10-30T18:00:00Z'))).toBe('2026-10-31');
  });
});
