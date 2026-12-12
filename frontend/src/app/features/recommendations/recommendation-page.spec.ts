import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { emptyRecommendationOverview, olderOnlyOverview, recommendationOverview } from '../../testing/recommendation-fixtures';
import { RecommendationOverview } from '../../core/models/recommendation.model';
import { RecommendationPage } from './recommendation-page';

describe('RecommendationPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function start(body: RecommendationOverview) {
    const fixture = TestBed.createComponent(RecommendationPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/v1/recommendations' && r.params.get('brokerage') === 'TCBS').flush(body);
    fixture.detectChanges();
    return fixture;
  }

  function text(el: Element | null): string {
    return (el?.textContent ?? '').replace(/\s+/g, ' ');
  }

  it('lists current tickers with the rating, text, date and source links, and the disclaimer', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;

    const current = el.querySelector('[data-testid="current"]');
    expect(current?.querySelector('[data-testid="ticker-AAA"]')).not.toBeNull();
    expect(current?.querySelector('[data-testid="ticker-BBB"]')).not.toBeNull();
    expect(current?.querySelector('[data-testid="ticker-CCC"]')).toBeNull();

    const bbb = el.querySelector('[data-testid="ticker-BBB"]') as HTMLElement;
    expect(text(bbb.querySelector('[data-testid="rating"]'))).toContain('Nắm giữ');
    expect(text(bbb.querySelector('[data-testid="content"]'))).toContain('Synthetic recommendation text i3.');
    expect(text(bbb)).toContain('05/12/2026');
    expect(bbb.querySelector('a[href="/emails/m-i3"]')).not.toBeNull();

    const aaa = el.querySelector('[data-testid="ticker-AAA"]') as HTMLElement;
    expect(aaa.querySelector('a[href="/documents/d1"]')).not.toBeNull();
    expect(text(el)).toContain("not Investary's advice");
  });

  it('shows the translation TCBS published, labelled, with the original rating', () => {
    const fixture = start(recommendationOverview());
    const aaa = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="ticker-AAA"]') as HTMLElement;

    expect(text(aaa.querySelector('[data-testid="rating"]'))).toContain('Awaiting Buy');
    expect(text(aaa)).toContain('(vi: Chờ mua)');
    expect(text(aaa)).toContain('Source-provided translation (en)');
    expect(text(aaa.querySelector('[data-testid="content"]'))).toContain('synthetic English text');
  });

  it('expands earlier ratings of a ticker', () => {
    const fixture = start(recommendationOverview());
    const aaa = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="ticker-AAA"]') as HTMLElement;
    expect(aaa.querySelector('[data-testid="history"]')).toBeNull();

    (aaa.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();

    const history = aaa.querySelector('[data-testid="history"]');
    expect(text(history)).toContain('20/11/2026');
    expect(text(history)).toContain('Nắm giữ');
  });

  it('hides older recommendations behind a toggle', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;
    const toggle = el.querySelector('[data-testid="toggle-older"]') as HTMLButtonElement;
    expect(text(toggle)).toContain('Show older recommendations (1)');
    expect(el.querySelector('[data-testid="ticker-CCC"]')).toBeNull();

    toggle.click();
    fixture.detectChanges();

    const ccc = el.querySelector('[data-testid="ticker-CCC"]') as HTMLElement;
    expect(text(ccc)).toContain('Theo dõi');
    expect(text(ccc)).toContain('Older');
  });

  it('says when nothing is current', () => {
    const fixture = start(olderOnlyOverview());
    expect(text((fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-current"]'))).toContain('last 30 days');
  });

  it('shows an empty state without recommendations', () => {
    const fixture = start(emptyRecommendationOverview());
    expect(text(fixture.nativeElement)).toContain('No TCBS recommendations yet');
  });

  it('shows an error when loading fails', () => {
    const fixture = TestBed.createComponent(RecommendationPage);
    fixture.detectChanges();
    http.expectOne((r) => r.url === '/api/v1/recommendations').flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(text(fixture.nativeElement)).toContain('Could not load the recommendations.');
  });
});
