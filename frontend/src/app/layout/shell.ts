import { Component, ElementRef, HostListener, LOCALE_ID, computed, effect, inject, signal, untracked, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { alternateLanguageUrl, otherLanguage, toLanguage } from '../core/i18n/language';
import { NotificationBell } from '../shared/components/notification-bell';

export interface NavLink {
  path: string;
  label: string;
}

/** A top-level navigation item: a plain link, or a group whose links open in a dropdown. */
export type NavItem = ({ kind: 'link' } & NavLink) | { kind: 'group'; id: string; label: string; links: NavLink[] };

/**
 * The main navigation. Add a new page to the group it belongs to rather than as a new top-level item, so the top bar
 * stays on one row.
 */
export function navItems(): NavItem[] {
  return [
    { kind: 'link', path: '/dashboard', label: $localize`:@@nav.dashboard:Dashboard` },
    {
      kind: 'group',
      id: 'research',
      label: $localize`:@@nav.group.research:Research`,
      links: [
        { path: '/documents', label: $localize`:@@nav.documents:Document library` },
        { path: '/emails', label: $localize`:@@nav.emails:Email research` },
        { path: '/briefs', label: $localize`:@@nav.briefs:Daily brief` },
        { path: '/assistant', label: $localize`:@@nav.assistant:Research assistant` },
        { path: '/notebooks', label: $localize`:@@nav.notebooks:Notebooks` },
        { path: '/notes', label: $localize`:@@nav.notes:Notes` },
      ],
    },
    {
      kind: 'group',
      id: 'tcbs',
      label: $localize`:@@nav.group.tcbs:TCBS`,
      links: [
        { path: '/allocation', label: $localize`:@@nav.allocation:TCBS allocation` },
        { path: '/recommendations', label: $localize`:@@nav.recommendations:TCBS recommendations` },
      ],
    },
    {
      kind: 'group',
      id: 'investing',
      label: $localize`:@@nav.group.investing:Investing`,
      links: [
        { path: '/portfolios', label: $localize`:@@nav.portfolios:Portfolios` },
        { path: '/journal', label: $localize`:@@nav.journal:Journal` },
        { path: '/profile', label: $localize`:@@nav.profile:Profile` },
      ],
    },
    { kind: 'link', path: '/automation', label: $localize`:@@nav.automation:Automation` },
  ];
}

/** True when `url` is the page at `path` or below it (ignoring the query string and fragment). */
export function isUnder(url: string, path: string): boolean {
  const pathOnly = url.split(/[?#]/)[0];
  return pathOnly === path || pathOnly.startsWith(`${path}/`);
}

@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, NotificationBell],
  template: `
    <header class="topbar">
      <a routerLink="/" class="brand" aria-label="Investary home" i18n-aria-label="@@shell.home">
        <span class="brand__mark" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.2">
            <path d="M4 17l5-5 4 4 7-8" />
          </svg>
        </span>
        <span class="brand__name">Investary</span>
      </a>
      <button
        type="button"
        class="topbar__toggle"
        [attr.aria-expanded]="menuOpen()"
        aria-controls="main-nav"
        (click)="menuOpen.set(!menuOpen())"
        i18n="@@shell.menu"
      >
        Menu
      </button>
      <nav #nav id="main-nav" class="nav" [class.nav--open]="menuOpen()" (click)="onNavClick($event)">
        @for (item of items; track item.label) {
          @if (item.kind === 'link') {
            <a [routerLink]="item.path" routerLinkActive="nav__link--active" class="nav__link">{{ item.label }}</a>
          } @else {
            <div class="nav__group" [class.nav__group--open]="openGroup() === item.id" [attr.data-group]="item.id">
              <button
                type="button"
                class="nav__link nav__group-toggle"
                [class.nav__link--active]="activeGroup() === item.id"
                [attr.aria-expanded]="openGroup() === item.id"
                [attr.aria-controls]="'nav-menu-' + item.id"
                (click)="toggleGroup(item.id)"
              >
                {{ item.label }}
              </button>
              <ul class="nav__menu" [id]="'nav-menu-' + item.id">
                @for (link of item.links; track link.path) {
                  <li>
                    <a [routerLink]="link.path" routerLinkActive="nav__menu-link--active" class="nav__menu-link">{{ link.label }}</a>
                  </li>
                }
              </ul>
            </div>
          }
        }
      </nav>
      <div class="topbar__end">
        <div class="lang-switch" role="group" aria-label="Language" i18n-aria-label="@@shell.language">
          @for (option of languages; track option) {
            @if (option === language) {
              <span class="lang-switch__option lang-switch__option--active" aria-current="true">{{ option.toUpperCase() }}</span>
            } @else {
              <a
                class="lang-switch__option"
                [href]="alternateUrl()"
                [attr.hreflang]="option"
                [attr.lang]="option"
                [attr.aria-label]="switchLabel"
                >{{ option.toUpperCase() }}</a
              >
            }
          }
        </div>
        <app-notification-bell />
      </div>
    </header>
    <main class="content">
      <router-outlet />
    </main>
    <footer class="footer" i18n="@@shell.footer">
      Investary · Phase 5 · local single-user mode, no authentication · not investment advice
    </footer>
  `,
})
export class Shell {
  private readonly router = inject(Router);
  private readonly nav = viewChild.required<ElementRef<HTMLElement>>('nav');

  protected readonly items = navItems();
  protected readonly menuOpen = signal(false);
  /** The id of the group whose dropdown is open; one at a time. */
  protected readonly openGroup = signal<string | null>(null);
  protected readonly language = toLanguage(inject(LOCALE_ID));
  protected readonly languages = ['vi', 'en'] as const;
  protected readonly switchLabel =
    otherLanguage(this.language) === 'en'
      ? $localize`:@@shell.switchToEnglish:Switch to English`
      : $localize`:@@shell.switchToVietnamese:Switch to Vietnamese`;

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    { initialValue: this.router.url },
  );

  protected readonly alternateUrl = computed(() => alternateLanguageUrl(this.language, this.url()));

  /** The group that holds the current page, highlighted like an active link. */
  protected readonly activeGroup = computed(() => {
    const url = this.url();
    for (const item of this.items) {
      if (item.kind === 'group' && item.links.some((link) => isUnder(url, link.path))) {
        return item.id;
      }
    }
    return null;
  });

  constructor() {
    // Any navigation closes an open dropdown.
    effect(() => {
      this.url();
      untracked(() => this.openGroup.set(null));
    });
  }

  protected toggleGroup(id: string): void {
    this.openGroup.set(this.openGroup() === id ? null : id);
  }

  /** Choosing a link closes the dropdown and the mobile menu; clicks on a group toggle do not. */
  protected onNavClick(event: Event): void {
    if ((event.target as HTMLElement | null)?.closest('a')) {
      this.openGroup.set(null);
      this.menuOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  protected closeMenus(): void {
    this.openGroup.set(null);
  }

  @HostListener('document:click', ['$event'])
  protected closeOnOutsideClick(event: Event): void {
    if (this.openGroup() && !this.nav().nativeElement.contains(event.target as Node)) {
      this.openGroup.set(null);
    }
  }
}
