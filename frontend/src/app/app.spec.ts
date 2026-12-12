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
    const links = Array.from(el.querySelectorAll('.nav__link')).map((a) => a.textContent?.trim());
    expect(el.querySelector('app-notification-bell')).not.toBeNull();
    expect(links).toEqual(['Dashboard', 'Document library', 'Email research', 'Portfolios', 'Journal', 'Profile', 'Daily brief', 'TCBS allocation', 'TCBS recommendations', 'Research assistant', 'Notebooks', 'Notes', 'Automation']);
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
  it('opens the mobile menu and closes it when a link is chosen', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const toggle = el.querySelector('.topbar__toggle') as HTMLButtonElement;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector('#main-nav')?.classList).toContain('nav--open');

    (el.querySelector('#main-nav') as HTMLElement).click();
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
