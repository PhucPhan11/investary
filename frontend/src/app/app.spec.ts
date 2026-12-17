import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { App } from './app';

@Component({ template: '<p class="page">emails page</p>' })
class EmailsStub {}

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([{ path: 'emails', component: EmailsStub }]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('renders the shell with brand and navigation', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.brand__name')?.textContent).toContain('Investary');
    const top = Array.from(el.querySelectorAll('#main-nav > .nav__link, #main-nav > .nav__group > .nav__group-toggle')).map((a) => a.textContent?.trim());
    expect(el.querySelector('app-notification-bell')).not.toBeNull();
    expect(top).toEqual(['Dashboard', 'Research', 'TCBS', 'Investing', 'Automation']);

    const groups = Object.fromEntries(
      Array.from(el.querySelectorAll('.nav__group')).map((g) => [
        g.getAttribute('data-group'),
        Array.from(g.querySelectorAll('.nav__menu-link')).map((a) => a.textContent?.trim()),
      ]),
    );
    expect(groups).toEqual({
      research: ['Document library', 'Email research', 'Daily brief', 'Research assistant', 'Notebooks', 'Notes'],
      tcbs: ['TCBS allocation', 'TCBS recommendations'],
      investing: ['Portfolios', 'Journal', 'Profile'],
    });
    const hrefs = Array.from(el.querySelectorAll('#main-nav a')).map((a) => a.getAttribute('href'));
    expect(hrefs).toHaveLength(13);
    expect(hrefs).toContain('/recommendations');
  });

  it('opens one group dropdown at a time and closes it on Escape, an outside click or a chosen link', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    document.body.appendChild(el);
    const group = (id: string) => el.querySelector(`[data-group="${id}"]`) as HTMLElement;
    const toggle = (id: string) => group(id).querySelector('.nav__group-toggle') as HTMLButtonElement;
    const open = () => Array.from(el.querySelectorAll('.nav__group--open')).map((g) => g.getAttribute('data-group'));

    toggle('research').click();
    fixture.detectChanges();
    expect(open()).toEqual(['research']);
    expect(toggle('research').getAttribute('aria-expanded')).toBe('true');

    toggle('tcbs').click();
    fixture.detectChanges();
    expect(open()).toEqual(['tcbs']);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(open()).toEqual([]);

    toggle('investing').click();
    fixture.detectChanges();
    (el.querySelector('.content') as HTMLElement).click();
    fixture.detectChanges();
    expect(open()).toEqual([]);

    toggle('research').click();
    fixture.detectChanges();
    (group('research').querySelector('a[href="/emails"]') as HTMLAnchorElement).click();
    fixture.detectChanges();
    expect(open()).toEqual([]);
    el.remove();
  });

  it('highlights the group that holds the current page', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    await TestBed.inject(Router).navigateByUrl('/emails?page=2');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const active = Array.from(el.querySelectorAll('.nav__group-toggle.nav__link--active')).map((b) => b.textContent?.trim());
    expect(active).toEqual(['Research']);
  });

  it('shows the current language and links to the other build', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    // Tests run in the source locale (en).
    expect(el.querySelector('.lang-switch__option--active')?.textContent?.trim()).toBe('EN');
    const link = el.querySelector('a.lang-switch__option') as HTMLAnchorElement;
    expect(link.textContent?.trim()).toBe('VI');
    expect(link.getAttribute('hreflang')).toBe('vi');
    expect(link.getAttribute('href')).toBe('/vi/');
    expect(link.getAttribute('aria-label')).toBe('Switch to Vietnamese');
  });
  it('opens the mobile menu, keeps it open on a group toggle and closes it when a link is chosen', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const toggle = el.querySelector('.topbar__toggle') as HTMLButtonElement;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector('#main-nav')?.classList).toContain('nav--open');

    (el.querySelector('[data-group="research"] .nav__group-toggle') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#main-nav')?.classList).toContain('nav--open');

    (el.querySelector('#main-nav a[href="/notes"]') as HTMLAnchorElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#main-nav')?.classList).not.toContain('nav--open');
  });

  it('keeps the language link on the current page after navigation', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    await TestBed.inject(Router).navigateByUrl('/emails?page=2');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page')?.textContent).toContain('emails page');
    expect(el.querySelector('a.lang-switch__option')?.getAttribute('href')).toBe('/vi/emails?page=2');
  });
});
