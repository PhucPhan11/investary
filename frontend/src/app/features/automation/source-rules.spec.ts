import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { SourceRule } from '../../core/models/automation.model';
import { SourceRules, validateRule } from './source-rules';

const RULE: SourceRule = {
  id: 'r1',
  name: 'TCBS',
  senderAddresses: [],
  senderDomains: ['tcbs.com.vn'],
  subjectKeywords: [],
  gmailQuery: null,
  enabled: true,
  autoImport: true,
  autoPdfDownload: false,
  createdAt: '2026-10-01T00:00:00Z',
  updatedAt: '2026-10-01T00:00:00Z',
  warnings: ['NO_SUBJECT_FILTER'],
};

describe('SourceRules', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SourceRules],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(rules: SourceRule[] = [RULE]) {
    const fixture = TestBed.createComponent(SourceRules);
    fixture.detectChanges();
    http.expectOne('/api/v1/automation/sources').flush(rules);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function component(fixture: { componentInstance: SourceRules }) {
    return fixture.componentInstance as unknown as {
      draft: { name: string; senderDomains: string; senderAddresses: string; autoPdfDownload: boolean };
      acknowledged: boolean;
      save: () => void;
      confirm: (message: string) => boolean;
    };
  }

  it('validates rules like the backend', () => {
    const base = { name: 'X', senderAddresses: '', senderDomains: '', subjectKeywords: '', gmailQuery: '', enabled: true, autoImport: true,
      autoPdfDownload: false };
    expect(validateRule(base)['senderAddresses']).toBe('Add at least one sender address or domain.');
    expect(validateRule({ ...base, senderDomains: 'not a domain' })['senderDomains']).toContain('is not a valid domain');
    expect(validateRule({ ...base, senderAddresses: 'TCBS <a@tcbs.com.vn>' })['senderAddresses']).toContain('not a valid email');
    expect(validateRule({ ...base, name: ' ', senderDomains: 'tcbs.com.vn' })['name']).toBe('Enter a name.');
    expect(validateRule({ ...base, senderDomains: '@TCBS.com.vn' })).toEqual({});
  });

  it('lists rules with their warnings and does not submit an invalid form', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('*@tcbs.com.vn');
    expect(el.textContent).toContain('No subject filter');

    component(fixture).draft.name = 'SSI';
    component(fixture).save();
    fixture.detectChanges();
    http.expectNone('/api/v1/automation/sources');
    expect(el.textContent).toContain('Add at least one sender address or domain.');
  });

  function type(fixture: { nativeElement: HTMLElement; detectChanges: () => void }, name: string, value: string) {
    const input = fixture.nativeElement.querySelector(`[name=${name}]`) as HTMLInputElement | HTMLTextAreaElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  it('requires an acknowledgement for a public mailbox domain', async () => {
    const fixture = await render([]);
    const c = component(fixture);
    type(fixture, 'name', 'Analyst');
    type(fixture, 'senderDomains', 'gmail.com');
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid=broad-warning]')).not.toBeNull();

    c.save();
    const first = http.expectOne({ method: 'POST', url: '/api/v1/automation/sources' });
    expect(first.request.body.acknowledgeBroadRule).toBeUndefined();
    expect(first.request.body.autoPdfDownload).toBe(false);
    first.flush({ code: 'BROAD_SOURCE_RULE', domains: ['gmail.com'] }, { status: 422, statusText: 'Unprocessable' });

    c.acknowledged = true;
    c.save();
    const second = http.expectOne({ method: 'POST', url: '/api/v1/automation/sources' });
    expect(second.request.body.acknowledgeBroadRule).toBe(true);
    second.flush({ ...RULE, id: 'r2', name: 'Analyst' });
    http.expectOne('/api/v1/automation/sources').flush([]);
  });

  it('asks before enabling automatic PDF downloads and toggles a rule', async () => {
    const fixture = await render();
    const c = component(fixture);
    vi.spyOn(c, 'confirm').mockReturnValue(false);
    const box = (fixture.nativeElement as HTMLElement).querySelector('input[name=autoPdfDownload]') as HTMLInputElement;
    box.checked = true;
    box.dispatchEvent(new Event('change'));
    expect(c.draft.autoPdfDownload).toBe(false);
    expect(box.checked).toBe(false);

    const disable = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Disable');
    (disable as HTMLButtonElement).click();
    const put = http.expectOne({ method: 'PUT', url: '/api/v1/automation/sources/r1' });
    expect(put.request.body.enabled).toBe(false);
    put.flush({ ...RULE, enabled: false });
    http.expectOne('/api/v1/automation/sources').flush([{ ...RULE, enabled: false }]);
  });
  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === text) as HTMLButtonElement;
  }

  const submit = (el: HTMLElement) => (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));

  it('checks list sizes, keyword length and the Gmail search length', () => {
    const base = { name: 'X', senderAddresses: '', senderDomains: 'tcbs.com.vn', subjectKeywords: '', gmailQuery: '', enabled: true, autoImport: true,
      autoPdfDownload: false };
    const many = (n: number, f: (i: number) => string) => Array.from({ length: n }, (_, i) => f(i)).join('\n');
    expect(validateRule({ ...base, name: 'x'.repeat(101) })['name']).toBe('At most 100 characters.');
    expect(validateRule({ ...base, senderAddresses: many(51, (i) => `a${i}@tcbs.com.vn`) })['senderAddresses']).toBe('At most 50 addresses.');
    expect(validateRule({ ...base, senderDomains: many(51, (i) => `d${i}.com.vn`) })['senderDomains']).toBe('At most 50 domains.');
    expect(validateRule({ ...base, subjectKeywords: many(21, (i) => `k${i}`) })['subjectKeywords']).toBe('At most 20 keywords.');
    expect(validateRule({ ...base, subjectKeywords: 'x'.repeat(101) })['subjectKeywords']).toContain('at most 100 characters');
    expect(validateRule({ ...base, gmailQuery: 'x'.repeat(501) })['gmailQuery']).toBe('At most 500 characters.');
    expect(validateRule({ ...base, senderAddresses: 'research@tcbs.com.vn, desk@ssi.com.vn', subjectKeywords: 'Bản tin, Báo cáo' })).toEqual({});
  });

  it('shows every option and warning of a rule and the empty and error states', async () => {
    const fixture = await render([
      { ...RULE, enabled: false, autoImport: false, autoPdfDownload: true, senderAddresses: ['a@gmail.com'], senderDomains: ['gmail.com', 'yahoo.com'],
        warnings: ['PUBLIC_MAIL_DOMAIN', 'MANY_DOMAINS'], gmailQuery: 'from:a' },
      { ...RULE, id: 'r2', name: 'SSI', subjectKeywords: ['Bản tin'], warnings: [] },
    ]);
    const el = fixture.nativeElement as HTMLElement;
    const first = el.querySelector('[data-rule="TCBS"]') as HTMLElement;
    expect(first.textContent).toContain('a@gmail.com, *@gmail.com, *@yahoo.com');
    expect(first.textContent).toContain('Gmail search: from:a');
    expect(first.textContent).toContain('Disabled');
    expect(first.textContent).toContain('Record only');
    expect(first.textContent).toContain('Auto PDF download');
    expect(first.textContent).toContain('Public mailbox');
    expect(first.textContent).toContain('Many domains');
    expect(first.querySelector('[title]')?.getAttribute('title')).toContain('public mailbox domain');
    expect(button(first, 'Enable')).toBeTruthy();
    expect(el.querySelector('[data-rule="SSI"]')?.textContent).toContain('Bản tin');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [SourceRules], providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const empty = await render([]);
    expect(empty.nativeElement.textContent).toContain('No sources yet');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [SourceRules], providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const failed = TestBed.createComponent(SourceRules);
    failed.detectChanges();
    http.expectOne('/api/v1/automation/sources').flush({}, { status: 500, statusText: 'Error' });
    failed.detectChanges();
    expect(failed.nativeElement.querySelector('.alert--error')?.textContent).toContain('load the source rules');
  });

  it('edits a rule, shows field errors from the backend and saves it', async () => {
    const fixture = await render([{ ...RULE, senderAddresses: ['research@tcbs.com.vn'], subjectKeywords: ['Bản tin'], gmailQuery: 'label:x' }]);
    const el = fixture.nativeElement as HTMLElement;
    button(el, 'Edit').click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).toContain('Edit source');
    expect((el.querySelector('[name=senderAddresses]') as HTMLTextAreaElement).value).toBe('research@tcbs.com.vn');
    expect((el.querySelector('[name=gmailQuery]') as HTMLInputElement).value).toBe('label:x');

    type(fixture, 'gmailQuery', '  ');
    submit(el);
    const failed = http.expectOne({ method: 'PUT', url: '/api/v1/automation/sources/r1' });
    expect(failed.request.body.gmailQuery).toBeNull();
    expect(failed.request.body.subjectKeywords).toEqual(['Bản tin']);
    failed.flush({ code: 'VALIDATION_FAILED', errors: { name: 'Name already used' } }, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(el.querySelector('.field__error')?.textContent).toContain('Name already used');
    expect(el.querySelector('.alert--error')).not.toBeNull();

    submit(el);
    http.expectOne({ method: 'PUT', url: '/api/v1/automation/sources/r1' }).flush(RULE);
    http.expectOne('/api/v1/automation/sources').flush([RULE]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Add source');

    button(el, 'Edit').click();
    fixture.detectChanges();
    button(el, 'Cancel').click();
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Edit source');
  });

  it('turns on automatic PDF download only after confirmation', async () => {
    const fixture = await render([]);
    const c = component(fixture);
    vi.spyOn(c, 'confirm').mockReturnValue(true);
    const box = (fixture.nativeElement as HTMLElement).querySelector('input[name=autoPdfDownload]') as HTMLInputElement;
    box.checked = true;
    box.dispatchEvent(new Event('change'));
    expect(c.draft.autoPdfDownload).toBe(true);
    box.checked = false;
    box.dispatchEvent(new Event('change'));
    expect(c.draft.autoPdfDownload).toBe(false);
  });

  it('deletes a rule only after confirmation and reports toggle and delete failures', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const confirm = vi.spyOn(component(fixture), 'confirm').mockReturnValue(false);
    button(el, 'Delete').click();
    expect(confirm.mock.calls[0][0]).toContain('"TCBS"');
    http.expectNone({ method: 'DELETE' });

    confirm.mockReturnValue(true);
    button(el, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/automation/sources/r1' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('delete the source rule');

    button(el, 'Delete').click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/automation/sources/r1' }).flush(null);
    http.expectOne('/api/v1/automation/sources').flush([RULE]);
    fixture.detectChanges();

    button(el, 'Disable').click();
    http.expectOne({ method: 'PUT', url: '/api/v1/automation/sources/r1' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('change the source');
    (el.querySelector('.alert__close') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')).toBeNull();
  });
});
