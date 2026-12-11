import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { notification } from '../../testing/automation-fixtures';
import { NotificationBell } from './notification-bell';


describe('NotificationBell', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [NotificationBell],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([{ path: '**', children: [] }])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function render(count: number) {
    const fixture = TestBed.createComponent(NotificationBell);
    http.expectOne('/api/v1/notifications/unread-count').flush({ count });
    fixture.detectChanges();
    return fixture;
  }

  it('shows the unread count and refreshes it every minute', () => {
    const fixture = render(3);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-testid=unread-count]')?.textContent).toBe('3');
    expect(el.querySelector('button')?.getAttribute('aria-label')).toBe('Notifications, 3 unread');

    vi.advanceTimersByTime(60_000);
    http.expectOne('/api/v1/notifications/unread-count').flush({ count: 0 });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid=unread-count]')).toBeNull();
  });

  it('opens the latest notifications with links and marks one read', () => {
    const fixture = render(1);
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.bell__button') as HTMLButtonElement).click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({ content: [notification(),
      notification({ id: 'n2', type: 'DAILY_BRIEF_READY', title: 'Daily brief for 2026-11-01 is ready', entityType: 'BRIEF', entityId: 'b1',
        read: true })], page: 0, size: 10, totalElements: 2, totalPages: 1 });
    fixture.detectChanges();

    const items = el.querySelectorAll('.notification-item');
    expect(items).toHaveLength(2);
    expect(items[0].classList).toContain('notification-item--unread');
    expect(items[0].querySelector('a')?.getAttribute('href')).toBe('/emails/e1');
    expect(items[1].querySelector('a')?.getAttribute('href')).toBe('/briefs/b1');

    (items[0].querySelector('.notification-item__meta button') as HTMLButtonElement).click();
    http.expectOne({ method: 'PATCH', url: '/api/v1/notifications/n1/read' }).flush(notification({ read: true, readAt: '2026-11-01T03:00:00Z' }));
    http.expectOne('/api/v1/notifications/unread-count').flush({ count: 0 });
    fixture.detectChanges();
    expect(el.querySelectorAll('.notification-item--unread')).toHaveLength(0);
  });

  it('marks everything read', () => {
    const fixture = render(2);
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.bell__button') as HTMLButtonElement).click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({ content: [notification()], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    (el.querySelector('.bell__head button') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/v1/notifications/read-all' }).flush({ updated: 2 });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid=unread-count]')).toBeNull();
  });
  it('caps the count, refreshes on window focus and treats a failed count as zero', () => {
    const fixture = render(150);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-testid=unread-count]')?.textContent).toBe('99+');
    window.dispatchEvent(new Event('focus'));
    http.expectOne('/api/v1/notifications/unread-count').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.querySelector('[data-testid=unread-count]')).toBeNull();
    expect(el.querySelector('button')?.getAttribute('aria-label')).toBe('Notifications');
  });

  it('shows the empty and error states, closes with Escape and on opening an item', () => {
    const fixture = render(0);
    const el = fixture.nativeElement as HTMLElement;
    const bell = el.querySelector('.bell__button') as HTMLButtonElement;
    bell.click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Notifications could not be loaded.');
    expect((el.querySelector('.bell__head button') as HTMLButtonElement).disabled).toBe(true);

    bell.click();
    fixture.detectChanges();
    expect(el.querySelector('#notification-panel')).toBeNull();

    bell.click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(el.textContent).toContain('No notifications yet.');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(el.querySelector('#notification-panel')).toBeNull();

    bell.click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({
      content: [notification(), notification({ id: 'n3', read: true, entityType: 'GMAIL', entityId: 'g1' }), notification({ id: 'n4', entityId: null })],
      page: 0, size: 10, totalElements: 3, totalPages: 1,
    });
    fixture.detectChanges();
    expect(el.querySelectorAll('.notification-item')[2].querySelector('a')).toBeNull();
    (el.querySelectorAll('.notification-item')[1].querySelector('a') as HTMLAnchorElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#notification-panel')).toBeNull();
    http.expectNone((r) => r.method === 'PATCH');

    bell.click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({ content: [notification()], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    (el.querySelector('.notification-item a') as HTMLAnchorElement).click();
    http.expectOne({ method: 'PATCH', url: '/api/v1/notifications/n1/read' }).flush(notification({ read: true }));
    http.expectOne('/api/v1/notifications/unread-count').flush({ count: 0 });

    bell.click();
    http.expectOne('/api/v1/notifications?page=0&size=10').flush({ content: [notification({ read: true })], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    expect(el.querySelector('.notification-item__meta button')?.textContent).toContain('Mark unread');
    (el.querySelector('a[href="/notifications"]') as HTMLAnchorElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#notification-panel')).toBeNull();
    fixture.destroy();
    vi.advanceTimersByTime(120_000);
    http.expectNone('/api/v1/notifications/unread-count');
  });
});
