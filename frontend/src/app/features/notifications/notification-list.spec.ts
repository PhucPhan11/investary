import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { notificationLink } from '../../core/api/notification-api.service';
import { notification } from '../../testing/automation-fixtures';
import { NotificationList } from './notification-list';

describe('NotificationList', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [NotificationList],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([{ path: '**', children: [] }])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render() {
    const fixture = TestBed.createComponent(NotificationList);
    fixture.detectChanges();
    http.expectOne('/api/v1/notifications?page=0&size=20').flush({
      content: [
        notification({ priority: 'HIGH', type: 'RESEARCH_RISK', title: 'Possible risk for IMP', entityType: 'ASSESSMENT', entityId: 'a1' }),
        notification({ id: 'n2', type: 'PROCESSING_FAILED', title: 'Processing failed: IMP', entityType: 'JOB', entityId: 'j1', read: true }),
      ],
      page: 0,
      size: 20,
      totalElements: 2,
      totalPages: 1,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('lists notifications with priority, type and links to what they refer to', async () => {
    const fixture = await render();
    const items = (fixture.nativeElement as HTMLElement).querySelectorAll('.notification-item');
    expect(items[0].textContent).toContain('High');
    expect(items[0].textContent).toContain('Possible risk');
    expect(items[0].querySelector('a')?.getAttribute('href')).toBe('/portfolios/p1');
    expect(items[1].querySelector('a')?.getAttribute('href')).toBe('/automation/jobs/j1');
  });

  it('toggles read state and filters unread notifications', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelectorAll('.notification-item .link-button')[1] as HTMLButtonElement).click();
    http.expectOne({ method: 'PATCH', url: '/api/v1/notifications/n2/unread' }).flush(notification({ id: 'n2', read: false }));
    fixture.detectChanges();
    expect(el.querySelectorAll('.notification-item--unread')).toHaveLength(2);

    const c = fixture.componentInstance as unknown as { unreadOnly: boolean; type: string; load: (page: number) => void };
    c.unreadOnly = true;
    c.type = 'RESEARCH_RISK';
    c.load(0);
    http.expectOne('/api/v1/notifications?page=0&size=20&unreadOnly=true&type=RESEARCH_RISK')
      .flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(el.textContent).toContain('No notifications');
  });
  it('links each kind of notification to its page', () => {
    const link = (entityType: string, overrides = {}) => notificationLink(notification({ entityType, entityId: 'x1', ...overrides } as never));
    expect(link('EMAIL')).toEqual(['/emails', 'x1']);
    expect(link('DOCUMENT')).toEqual(['/documents', 'x1']);
    expect(link('BRIEF')).toEqual(['/briefs', 'x1']);
    expect(link('PORTFOLIO')).toEqual(['/portfolios', 'p1']);
    expect(link('ASSESSMENT', { portfolioId: null })).toBeNull();
    expect(link('BRIEF_JOB')).toEqual(['/automation/jobs']);
    expect(link('GMAIL')).toEqual(['/automation']);
    expect(link('SOMETHING_ELSE')).toBeNull();
    expect(link('EMAIL', { entityId: null })).toBeNull();
  });

  it('filters with the form, marks all read and pages', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const type = el.querySelector('select[name="type"]') as HTMLSelectElement;
    type.value = 'SYNC_FAILED';
    type.dispatchEvent(new Event('change'));
    const unread = el.querySelector('input[name="unreadOnly"]') as HTMLInputElement;
    unread.checked = true;
    unread.dispatchEvent(new Event('change'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/notifications?page=0&size=20&unreadOnly=true&type=SYNC_FAILED').flush({
      content: [notification({ type: 'SYNC_FAILED', entityType: 'GMAIL', entityId: 'g' })], page: 0, size: 20, totalElements: 25, totalPages: 2,
    });
    fixture.detectChanges();
    expect(el.textContent).toContain('Gmail sync');

    ([...el.querySelectorAll('app-pager button')].find((b) => b.textContent?.includes('Next')) as HTMLButtonElement).click();
    http.expectOne('/api/v1/notifications?page=1&size=20&unreadOnly=true&type=SYNC_FAILED').flush({
      content: [notification({ id: 'n9', entityId: null })], page: 1, size: 20, totalElements: 25, totalPages: 2,
    });
    fixture.detectChanges();
    expect(el.querySelector('.notification-item a')).toBeNull();

    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Mark all read') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/notifications/read-all' }).flush({ updated: 1 });
    http.expectOne('/api/v1/notifications?page=1&size=20&unreadOnly=true&type=SYNC_FAILED').flush({ content: [], page: 1, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('marks an unread notification read when it is opened and reports failures', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelectorAll('.notification-item a')[0] as HTMLAnchorElement).click();
    http.expectOne({ method: 'PATCH', url: '/api/v1/notifications/n1/read' }).flush(notification({ read: true }));
    (el.querySelectorAll('.notification-item a')[1] as HTMLAnchorElement).click();
    http.expectNone((r) => r.method === 'PATCH');

    (el.querySelectorAll('.notification-item .link-button')[0] as HTMLButtonElement).click();
    http.expectOne({ method: 'PATCH', url: '/api/v1/notifications/n1/read' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('update the notification');

    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Mark all read') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/notifications/read-all' }).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('.alert--error')?.textContent).toContain('mark the notifications as read');
  });

  it('shows a load error', () => {
    const fixture = TestBed.createComponent(NotificationList);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Loading notifications');
    http.expectOne('/api/v1/notifications?page=0&size=20').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.alert--error')?.textContent).toContain('load the notifications');
  });
});
