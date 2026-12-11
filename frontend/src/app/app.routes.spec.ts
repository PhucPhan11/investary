import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { reflectComponentType, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { appConfig } from './app.config';
import { routes } from './app.routes';
import { DecisionDetail } from './features/journal/decision-detail';

function flatten(list: Route[], prefix = ''): { path: string; route: Route }[] {
  return list.flatMap((route) => {
    const path = [prefix, route.path].filter(Boolean).join('/');
    return [{ path, route }, ...flatten(route.children ?? [], path)];
  });
}

describe('app routes', () => {
  it('lazily loads a standalone component for every page and gives each page a title', async () => {
    const pages = flatten(routes).filter(({ route }) => route.loadComponent);
    expect(pages.length).toBeGreaterThan(25);
    for (const { path, route } of pages) {
      const component = (await route.loadComponent!()) as Type<unknown>;
      const mirror = reflectComponentType(component);
      expect(mirror?.isStandalone, `standalone component for /${path}`).toBe(true);
      if (!route.children) {
        expect(String(route.title), `title for /${path}`).toContain('Investary');
      }
    }
    // Loading every page chunk is slow under coverage instrumentation.
  }, 60_000);

  it('declares every navigation link of the shell as a route', () => {
    const paths = new Set(flatten(routes).map(({ path }) => path));
    for (const link of ['dashboard', 'documents', 'emails', 'portfolios', 'journal', 'profile', 'briefs', 'allocation', 'assistant', 'notebooks', 'notes', 'automation']) {
      expect(paths.has(link), link).toBe(true);
    }
  });

  describe('with the application config', () => {
    let http: HttpTestingController;

    beforeEach(() => {
      TestBed.configureTestingModule({ providers: [...appConfig.providers, provideHttpClientTesting()] });
      http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('binds the route parameter to the page input', async () => {
      const harness = await RouterTestingHarness.create();
      const page = await harness.navigateByUrl('/journal/d9', DecisionDetail);
      expect(page).toBeInstanceOf(DecisionDetail);
      http.expectOne('/api/v1/decisions/d9').flush({}, { status: 404, statusText: 'Not Found' });
      http.expectOne('/api/v1/decisions/d9/history').flush([]);
    });

    it('redirects the root and unknown addresses to the dashboard', async () => {
      const harness = await RouterTestingHarness.create();
      const router = TestBed.inject(Router);
      await harness.navigateByUrl('/');
      expect(router.url).toBe('/dashboard');
      await harness.navigateByUrl('/no-such-page');
      expect(router.url).toBe('/dashboard');
      http.match(() => true).forEach((request) => request.flush({}, { status: 503, statusText: 'Unavailable' }));
    });
  });
});
