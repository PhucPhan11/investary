import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Goal, InvestorProfile } from '../../core/models/portfolio.model';
import { InvestorProfilePage } from './investor-profile';

const empty: InvestorProfile = {
  configured: false,
  experienceLevel: null,
  riskTolerance: null,
  objectives: null,
  investmentHorizon: null,
  preferredInstruments: [],
  restrictions: null,
  liquidityNeeds: null,
  notes: null,
  updatedAt: null,
};

describe('InvestorProfilePage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InvestorProfilePage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render() {
    const fixture = TestBed.createComponent(InvestorProfilePage);
    fixture.detectChanges();
    http.expectOne('/api/v1/investor/profile').flush(empty);
    http.expectOne('/api/v1/investor/goals').flush([]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('saves the profile with the chosen preferences', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Not set yet');

    const risk = el.querySelector<HTMLSelectElement>('select[name="riskTolerance"]')!;
    risk.value = risk.options[2].value;
    risk.dispatchEvent(new Event('change'));
    const etf = Array.from(el.querySelectorAll<HTMLInputElement>('.checkbox-row input'))[1];
    etf.checked = true;
    etf.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));

    const request = http.expectOne('/api/v1/investor/profile');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body.riskTolerance).toBe('MODERATE');
    expect(request.request.body.preferredInstruments).toEqual(['ETF']);
    request.flush({ ...empty, configured: true, riskTolerance: 'MODERATE', preferredInstruments: ['ETF'] });
    fixture.detectChanges();
    expect(el.textContent).toContain('Profile saved.');
  });

  it('validates goals before sending them', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    const name = el.querySelector<HTMLInputElement>('input[name="goalName"]')!;
    name.value = 'Hưu trí';
    name.dispatchEvent(new Event('input'));
    const currency = el.querySelector<HTMLInputElement>('input[name="goalCurrency"]')!;
    currency.value = 'VN';
    currency.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(el.querySelector('.form-problems')!.textContent).toContain('3-letter currency');
    currency.value = 'vnd';
    currency.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelectorAll<HTMLFormElement>('form')[1].dispatchEvent(new Event('submit'));

    const request = http.expectOne('/api/v1/investor/goals');
    expect(request.request.body).toEqual({
      name: 'Hưu trí',
      description: null,
      targetAmount: null,
      targetDate: null,
      currency: 'VND',
      priority: 'MEDIUM',
      notes: null,
    });
    request.flush({});
    http.expectOne('/api/v1/investor/goals').flush([]);
  });
  const GOAL: Goal = {
    id: 'g1', name: 'Quỹ hưu trí', description: 'Tích lũy dài hạn', targetAmount: 2000000000, targetDate: '2040-01-01', currency: 'VND',
    priority: 'HIGH', notes: 'Mỗi tháng', createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z',
  };

  function setValue(el: HTMLElement, selector: string, value: string): void {
    const input = el.querySelector(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function buttonByText(el: HTMLElement, text: string, index = 0): HTMLButtonElement {
    return [...el.querySelectorAll('button')].filter((b) => b.textContent?.trim() === text)[index] as HTMLButtonElement;
  }

  it('shows the stored profile and goals and reports load errors', async () => {
    const fixture = TestBed.createComponent(InvestorProfilePage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Loading profile');
    http.expectOne('/api/v1/investor/profile').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne('/api/v1/investor/goals').flush([GOAL, { ...GOAL, id: 'g2', name: 'Dự phòng', description: null, targetAmount: null, targetDate: null }]);
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toBeTruthy();
    const rows = el.querySelectorAll('tbody tr');
    expect(rows[0].textContent).toContain('Tích lũy dài hạn');
    expect(rows[0].textContent).toContain('2,000,000,000 VND');
    expect(rows[1].textContent).toContain('—');
  });

  it('loads a configured profile, unticks an instrument and reports a failed save', async () => {
    const fixture = TestBed.createComponent(InvestorProfilePage);
    fixture.detectChanges();
    http.expectOne('/api/v1/investor/profile').flush({ ...empty, configured: true, riskTolerance: 'HIGH', preferredInstruments: ['STOCK', 'ETF'] });
    http.expectOne('/api/v1/investor/goals').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).not.toContain('Not set yet');
    expect(el.querySelector('.alert--error')?.textContent).toContain('goals');
    expect(el.textContent).toContain('No goals yet');

    const stock = el.querySelectorAll<HTMLInputElement>('.checkbox-row input')[0];
    expect(stock.checked).toBe(true);
    stock.checked = false;
    stock.dispatchEvent(new Event('change'));
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Saving');
    const request = http.expectOne('/api/v1/investor/profile');
    expect(request.request.body.preferredInstruments).toEqual(['ETF']);
    expect(request.request.body.riskTolerance).toBe('HIGH');
    request.flush({}, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('save the profile');
    expect(el.textContent).toContain('Save profile');
  });

  it('rejects a non-positive target amount', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    setValue(el, 'input[name="goalName"]', 'Mua nhà');
    setValue(el, 'input[name="goalAmount"]', '0');
    fixture.detectChanges();
    expect(el.querySelector('.form-problems')?.textContent).toContain('greater than 0');
    const add = buttonByText(el, 'Add goal');
    expect(add.disabled).toBe(true);
    el.querySelectorAll<HTMLFormElement>('form')[1].dispatchEvent(new Event('submit'));
    http.expectNone('/api/v1/investor/goals');
  });

  it('edits a goal, cancels an edit and deletes a goal after confirmation', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const fixture = TestBed.createComponent(InvestorProfilePage);
    fixture.detectChanges();
    http.expectOne('/api/v1/investor/profile').flush(empty);
    http.expectOne('/api/v1/investor/goals').flush([GOAL]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    buttonByText(el, 'Edit').click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).toContain('Edit goal');
    expect((el.querySelector('input[name="goalName"]') as HTMLInputElement).value).toBe('Quỹ hưu trí');
    buttonByText(el, 'Cancel').click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).toContain('New goal');
    expect((el.querySelector('input[name="goalName"]') as HTMLInputElement).value).toBe('');

    buttonByText(el, 'Edit').click();
    fixture.detectChanges();
    await fixture.whenStable();
    setValue(el, 'input[name="goalNotes"]', '  ');
    fixture.detectChanges();
    el.querySelectorAll<HTMLFormElement>('form')[1].dispatchEvent(new Event('submit'));
    const failed = http.expectOne({ method: 'PUT', url: '/api/v1/investor/goals/g1' });
    expect(failed.request.body).toEqual({
      name: 'Quỹ hưu trí', description: 'Tích lũy dài hạn', targetAmount: 2000000000, targetDate: '2040-01-01', currency: 'VND', priority: 'HIGH', notes: null,
    });
    failed.flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('save the goal');
    el.querySelectorAll<HTMLFormElement>('form')[1].dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'PUT', url: '/api/v1/investor/goals/g1' }).flush(GOAL);
    http.expectOne('/api/v1/investor/goals').flush([GOAL]);
    fixture.detectChanges();
    expect(el.textContent).toContain('New goal');

    buttonByText(el, 'Delete').click();
    http.expectNone({ method: 'DELETE' });
    confirm.mockReturnValue(true);
    buttonByText(el, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/investor/goals/g1' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('delete the goal');
    buttonByText(el, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/investor/goals/g1' }).flush(null);
    http.expectOne('/api/v1/investor/goals').flush([]);
    fixture.detectChanges();
    expect(el.textContent).toContain('No goals yet');
    confirm.mockRestore();
  });
  it('sends every profile and goal field the user fills in', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const choose = (name: string, index: number) => {
      const select = el.querySelector(`select[name="${name}"]`) as HTMLSelectElement;
      select.value = select.options[index].value;
      select.dispatchEvent(new Event('change'));
    };
    choose('experienceLevel', 3);
    choose('investmentHorizon', 3);
    setValue(el, 'textarea[name="objectives"]', 'Tăng trưởng dài hạn');
    setValue(el, 'textarea[name="restrictions"]', 'Không bất động sản');
    setValue(el, 'textarea[name="liquidityNeeds"]', 'Giữ 6 tháng chi tiêu');
    setValue(el, 'textarea[name="notes"]', 'Xem lại mỗi quý');
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const profile = http.expectOne({ method: 'PUT', url: '/api/v1/investor/profile' });
    expect(profile.request.body).toEqual({
      experienceLevel: 'INTERMEDIATE', riskTolerance: null, objectives: 'Tăng trưởng dài hạn', investmentHorizon: 'LONG', preferredInstruments: [],
      restrictions: 'Không bất động sản', liquidityNeeds: 'Giữ 6 tháng chi tiêu', notes: 'Xem lại mỗi quý',
    });
    profile.flush({ ...empty, configured: true });
    fixture.detectChanges();
    (el.querySelector('.alert--success .alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert--success')).toBeNull();

    setValue(el, 'input[name="goalName"]', ' Mua nhà ');
    choose('goalPriority', 0);
    setValue(el, 'input[name="goalAmount"]', '3000000000');
    setValue(el, 'input[name="goalDate"]', '2030-06-30');
    setValue(el, 'input[name="goalDescription"]', ' Căn hộ 2 phòng ');
    setValue(el, 'input[name="goalNotes"]', 'Ưu tiên');
    fixture.detectChanges();
    el.querySelectorAll<HTMLFormElement>('form')[1].dispatchEvent(new Event('submit'));
    const goal = http.expectOne({ method: 'POST', url: '/api/v1/investor/goals' });
    expect(goal.request.body).toEqual({
      name: 'Mua nhà', description: 'Căn hộ 2 phòng', targetAmount: 3000000000, targetDate: '2030-06-30', currency: 'VND', priority: 'HIGH', notes: 'Ưu tiên',
    });
    goal.flush(GOAL);
    http.expectOne('/api/v1/investor/goals').flush([GOAL]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect((el.querySelector('input[name="goalName"]') as HTMLInputElement).value).toBe('');
  });
});
