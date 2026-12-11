import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { SettingField, SettingsSection } from '../../core/models/automation.model';
import { AutomationSettingsPage, validateSection } from './automation-settings';
import { settingHelp, settingLabel } from './setting-labels';

function field(overrides: Partial<SettingField>): SettingField {
  return {
    name: 'intervalMinutes',
    label: 'Polling interval (minutes)',
    help: null,
    type: 'INTEGER',
    value: 30,
    defaultValue: 30,
    overridden: false,
    min: 5,
    max: 1440,
    options: [],
    nullable: false,
    appliesAfterRestart: false,
    readOnly: false,
    ...overrides,
  };
}

const GMAIL: SettingsSection = {
  section: 'gmail',
  version: 2,
  fields: [
    field({ name: 'pollingEnabled', label: 'Automatic polling', type: 'BOOLEAN', value: true, defaultValue: true, min: null, max: null }),
    field({}),
    field({ name: 'schedulerConfigured', label: 'Scheduler available', type: 'BOOLEAN', value: true, readOnly: true, min: null, max: null }),
  ],
};

const PROCESSING: SettingsSection = {
  section: 'processing',
  version: 0,
  fields: [
    field({ name: 'workerConcurrency', label: 'Background job concurrency', value: 4, defaultValue: 2, overridden: true, min: 1, max: 8,
      appliesAfterRestart: true }),
  ],
};

describe('AutomationSettingsPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AutomationSettingsPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render() {
    const fixture = TestBed.createComponent(AutomationSettingsPage);
    fixture.detectChanges();
    http.expectOne('/api/v1/portfolios').flush([]);
    http.expectOne('/api/v1/automation/settings').flush([GMAIL, PROCESSING]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function section(fixture: { nativeElement: HTMLElement }, name: string): HTMLElement {
    return fixture.nativeElement.querySelector(`[data-section=${name}]`) as HTMLElement;
  }

  it('validates bounds and required values like the backend', () => {
    expect(validateSection(GMAIL.fields, { pollingEnabled: true, intervalMinutes: 2, schedulerConfigured: true })['intervalMinutes'])
      .toBe('Must be between 5 and 1440.');
    expect(validateSection(GMAIL.fields, { pollingEnabled: true, intervalMinutes: null, schedulerConfigured: true })['intervalMinutes'])
      .toBe('Required.');
    expect(validateSection([field({ type: 'TIME', name: 't', min: null, max: null })], { t: '25:00' })['t']).toBe('Enter a time HH:mm.');
    expect(validateSection(GMAIL.fields, { pollingEnabled: false, intervalMinutes: 15, schedulerConfigured: false })).toEqual({});
  });

  it('shows defaults, read-only values and the restart note', async () => {
    const fixture = await render();
    const gmail = section(fixture, 'gmail');
    expect(gmail.textContent).toContain('Default: 30');
    expect(gmail.querySelector('[data-field=schedulerConfigured]')?.textContent).toContain('set in the configuration');
    const processing = section(fixture, 'processing');
    expect(processing.textContent).toContain('Applies after restart');
    expect(processing.textContent).toContain('Changed');
  });

  function type(fixture: { nativeElement: HTMLElement; detectChanges: () => void }, name: string, value: string) {
    const input = fixture.nativeElement.querySelector(`[data-field=${name}] input`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  it('saves only changed fields with the section version and shows backend field errors', async () => {
    const fixture = await render();
    type(fixture, 'intervalMinutes', '15');
    (section(fixture, 'gmail').querySelector('button[type=submit]') as HTMLButtonElement).click();
    const put = http.expectOne({ method: 'PUT', url: '/api/v1/automation/settings/gmail' });
    expect(put.request.body).toEqual({ version: 2, values: { intervalMinutes: 15 } });
    put.flush({ code: 'INVALID_SETTINGS', errors: { intervalMinutes: 'must be between 5 and 1440' } },
      { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(section(fixture, 'gmail').textContent).toContain('must be between 5 and 1440');
  });

  it('blocks an out-of-range value before calling the backend', async () => {
    const fixture = await render();
    type(fixture, 'intervalMinutes', '1');
    (section(fixture, 'gmail').querySelector('button[type=submit]') as HTMLButtonElement).click();
    fixture.detectChanges();
    http.expectNone('/api/v1/automation/settings/gmail');
    expect(section(fixture, 'gmail').textContent).toContain('Must be between 5 and 1440.');
  });

  it('resets an overridden field to its default', async () => {
    const fixture = await render();
    const reset = Array.from(section(fixture, 'processing').querySelectorAll('button')).find((b) => b.textContent?.includes('Reset'));
    (reset as HTMLButtonElement).click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/automation/settings/processing/workerConcurrency' })
      .flush({ ...PROCESSING, version: 1, fields: [{ ...PROCESSING.fields[0], value: 2, overridden: false }] });
    fixture.detectChanges();
    expect(section(fixture, 'processing').textContent).toContain('reset to the configured default');
    expect(section(fixture, 'processing').textContent).not.toContain('Changed');
  });
  const BRIEF: SettingsSection = {
    section: 'brief',
    version: 5,
    fields: [
      field({ name: 'enabled', type: 'BOOLEAN', value: false, defaultValue: true, min: null, max: null, overridden: true }),
      field({ name: 'scheduleTime', type: 'TIME', value: '07:30', defaultValue: '07:30', min: null, max: null, help: 'Cron 0 30 7 * * MON-FRI (custom cron)' }),
      field({ name: 'zone', type: 'ZONE', value: 'Asia/Ho_Chi_Minh', defaultValue: 'Asia/Ho_Chi_Minh', min: null, max: null }),
      field({ name: 'noResearchMode', type: 'ENUM', value: 'MINIMAL', defaultValue: 'MINIMAL', options: ['MINIMAL', 'SKIP'], min: null, max: null }),
      field({ name: 'defaultPortfolioId', type: 'UUID', value: 'p1', defaultValue: null, nullable: true, overridden: true, min: null, max: null }),
      field({ name: 'unknownText', label: 'Backend label', help: 'Backend help', type: 'TEXT' as SettingField['type'], value: null, defaultValue: null, nullable: true, min: null, max: null }),
    ],
  };

  async function renderBrief() {
    const fixture = TestBed.createComponent(AutomationSettingsPage);
    fixture.detectChanges();
    http.expectOne('/api/v1/portfolios').flush([{ id: 'p1', name: 'Dài hạn' }]);
    http.expectOne('/api/v1/automation/settings').flush([BRIEF]);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function submitSection(fixture: { nativeElement: HTMLElement }, name: string): void {
    (section(fixture, name).querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
  }

  it('checks whole numbers, enum options and skips read-only and optional fields', () => {
    const int = field({ name: 'n', min: null, max: null });
    expect(validateSection([int], { n: 2.5 })['n']).toBe('Enter a whole number.');
    expect(validateSection([field({ name: 'e', type: 'ENUM', options: ['A', 'B'], min: null, max: null })], { e: 'C' })['e']).toBe('Choose one of A, B.');
    expect(validateSection([field({ name: 'r', readOnly: true })], { r: null })).toEqual({});
    expect(validateSection([field({ name: 'o', nullable: true })], { o: '' })).toEqual({});
    expect(validateSection([field({ name: 'b', type: 'BOOLEAN', min: null, max: null })], {})).toEqual({});
    expect(validateSection([field({ name: 't', type: 'TIME', min: null, max: null })], { t: '7:05' })).toEqual({});
  });

  it('labels fields in the UI language and keeps backend text for unknown fields and custom crons', () => {
    expect(settingLabel('gmail', field({}))).toBe('Polling interval (minutes)');
    expect(settingLabel('future', field({ label: 'From backend' }))).toBe('From backend');
    expect(settingHelp('gmail', field({ help: null }))).toBeNull();
    expect(settingHelp('gmail', field({ help: 'backend help' }))).toBe('Time between scheduled syncs');
    expect(settingHelp('brief', field({ name: 'scheduleTime', help: 'Uses cron 0 0 7 * * *' }))).toBe('Uses cron 0 0 7 * * *');
    expect(settingHelp('future', field({ name: 'x', help: 'From backend' }))).toBe('From backend');
  });

  it('shows every field type of the brief section with readable defaults', async () => {
    const fixture = await renderBrief();
    const brief = section(fixture, 'brief');
    expect(brief.querySelector('[data-field=enabled]')?.textContent).toContain('Default: On');
    expect(brief.querySelector('[data-field=enabled]')?.textContent).toContain('Off');
    expect(brief.querySelector('[data-field=scheduleTime] input[type=time]')).not.toBeNull();
    expect(brief.querySelector('[data-field=scheduleTime]')?.textContent).toContain('custom cron');
    expect((brief.querySelector('[data-field=zone] select') as HTMLSelectElement).options.length).toBeGreaterThan(5);
    expect([...(brief.querySelector('[data-field=noResearchMode] select') as HTMLSelectElement).options].map((o) => o.value)).toEqual(['MINIMAL', 'SKIP']);
    expect(brief.querySelector('[data-field=defaultPortfolioId]')?.textContent).toContain('Default: Every portfolio');
    expect(brief.querySelector('[data-field=defaultPortfolioId] select')?.textContent).toContain('Dài hạn');
    expect(brief.querySelector('[data-field=unknownText]')?.textContent).toContain('Backend label');
    expect(brief.querySelector('[data-field=unknownText]')?.textContent).toContain('Default: Not set');
    expect((brief.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true);
    expect(brief.textContent).toContain('Save Daily brief');
  });

  it('says when nothing changed and saves a changed choice with the section version', async () => {
    const fixture = await renderBrief();
    submitSection(fixture, 'brief');
    fixture.detectChanges();
    expect(section(fixture, 'brief').querySelector('[data-testid=section-message]')?.textContent).toContain('Nothing changed.');
    http.expectNone((r) => r.method === 'PUT');

    const mode = section(fixture, 'brief').querySelector('[data-field=noResearchMode] select') as HTMLSelectElement;
    mode.value = 'SKIP';
    mode.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    submitSection(fixture, 'brief');
    fixture.detectChanges();
    expect(section(fixture, 'brief').textContent).toContain('Saving');
    const put = http.expectOne({ method: 'PUT', url: '/api/v1/automation/settings/brief' });
    expect(put.request.body).toEqual({ version: 5, values: { noResearchMode: 'SKIP' } });
    put.flush({ ...BRIEF, version: 6, fields: BRIEF.fields.map((f) => (f.name === 'noResearchMode' ? { ...f, value: 'SKIP', overridden: true } : f)) });
    fixture.detectChanges();
    expect(section(fixture, 'brief').querySelector('[data-testid=section-message]')?.textContent).toContain('Saved.');
  });

  it('explains a version conflict and other save failures', async () => {
    const fixture = await render();
    type(fixture, 'intervalMinutes', '20');
    submitSection(fixture, 'gmail');
    http.expectOne({ method: 'PUT', url: '/api/v1/automation/settings/gmail' }).flush({ code: 'SETTINGS_CONFLICT' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(section(fixture, 'gmail').textContent).toContain('changed elsewhere');

    submitSection(fixture, 'gmail');
    http.expectOne({ method: 'PUT', url: '/api/v1/automation/settings/gmail' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(section(fixture, 'gmail').querySelector('[data-testid=section-message]')?.textContent).toBeTruthy();
    expect((section(fixture, 'gmail').querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('queues a brief for the default portfolio and reports failures', async () => {
    const fixture = await renderBrief();
    const generate = [...section(fixture, 'brief').querySelectorAll('button')].find((b) => b.textContent?.includes('Generate a brief now')) as HTMLButtonElement;
    generate.click();
    http.expectOne({ method: 'POST', url: '/api/v1/briefs/generate' }).flush({}, { status: 429, statusText: 'Too Many Requests' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')).not.toBeNull();

    generate.click();
    const request = http.expectOne({ method: 'POST', url: '/api/v1/briefs/generate' });
    expect(request.request.body).toEqual({ portfolioId: 'p1', date: null });
    request.flush({ id: 'bj1' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--success')?.textContent).toContain('Brief generation was queued');
    expect(fixture.nativeElement.querySelector('.alert--success a[href="/briefs"]')).not.toBeNull();

    const reset = [...section(fixture, 'brief').querySelectorAll('button')].find((b) => b.textContent?.includes('Reset')) as HTMLButtonElement;
    reset.click();
    http.expectOne({ method: 'DELETE', url: '/api/v1/automation/settings/brief/enabled' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toContain('reset the setting');
  });

  it('shows a load error', () => {
    const fixture = TestBed.createComponent(AutomationSettingsPage);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading settings');
    http.expectOne('/api/v1/portfolios').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne('/api/v1/automation/settings').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toContain('load the settings');
    expect(fixture.nativeElement.textContent).not.toContain('Loading settings');
  });
});
