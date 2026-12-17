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

    (aaa.querySelector('[data-testid="toggle-history"]') as HTMLButtonElement).click();
    fixture.detectChanges();

    const history = aaa.querySelector('[data-testid="history"]');
    expect(text(history)).toContain('20/11/2026');
    expect(text(history)).toContain('Nắm giữ');
  });

  it('shows the previous rating when it changed', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;
    const aaa = el.querySelector('[data-testid="ticker-AAA"]') as HTMLElement;
    expect(text(aaa.querySelector('[data-testid="previous"]'))).toContain('Previously: Nắm giữ (20/11/2026)');
    expect(el.querySelector('[data-testid="ticker-BBB"] [data-testid="previous"]')).toBeNull();
  });

  it('splits the text into fact bullets with figures, without repeating the lead-in, and sets off TCBS view', () => {
    const fixture = start(recommendationOverview());
    const bbb = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="ticker-BBB"]') as HTMLElement;
    const body = bbb.querySelector('[data-testid="content"]') as HTMLElement;

    expect(text(body)).not.toContain('BBB - Nắm giữ -');
    const bullets = body.querySelectorAll('[data-testid="facts"] li');
    expect(bullets.length).toBe(3);
    expect(text(bullets[0])).toContain('Synthetic recommendation text i3.');
    const figures = [...body.querySelectorAll('strong')].map((s) => s.textContent?.trim());
    expect(figures).toContain('1.234 tỷ đồng');
    expect(figures).toContain('+12%');
    expect(figures).not.toContain('11/2026');
    expect(text(body.querySelector('[data-testid="view"]'))).toContain("TCBS's view");
    expect(text(body.querySelector('[data-testid="view"]'))).toContain('Chúng tôi đánh giá triển vọng ổn định.');

    const readMore = body.querySelector('[data-testid="read-more"]') as HTMLButtonElement;
    expect(text(readMore)).toContain('Read more (1)');
    readMore.click();
    fixture.detectChanges();
    expect(body.querySelectorAll('[data-testid="facts"] li').length).toBe(4);
    expect(text(readMore)).toContain('Show less');
  });

  it('colours each card by freshness and rating change, never by the rating, with a legend', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;
    (el.querySelector('[data-testid="toggle-older"]') as HTMLButtonElement).click();
    fixture.detectChanges();

    const expected: Record<string, [string, string]> = {
      AAA: ['changed', 'Rating changed'], // also within NEW_DAYS: changed wins
      BBB: ['new', 'New this week'],
      DDD: ['current', 'Current'],
      CCC: ['older', 'Older'],
    };
    for (const [ticker, [status, label]] of Object.entries(expected)) {
      const card = el.querySelector(`[data-testid="ticker-${ticker}"]`) as HTMLElement;
      expect(card.classList).toContain(`recommendation-card--${status}`);
      expect(text(card.querySelector('[data-testid="status"]'))).toContain(label);
      expect(card.querySelector('[data-testid="rating"]')?.className).toBe('badge badge--info');
    }

    const legend = el.querySelector('[data-testid="legend"]') as HTMLElement;
    expect(legend.querySelectorAll('[data-testid="status"]').length).toBe(4);
    expect(text(legend)).toContain('they are not a signal');
  });

  it('filters by status', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;
    const select = el.querySelector('[data-testid="status-filter"]') as HTMLSelectElement;
    select.value = 'current';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(el.querySelector('[data-testid="ticker-DDD"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="ticker-AAA"]')).toBeNull();
    expect(el.querySelector('[data-testid="ticker-BBB"]')).toBeNull();
    expect(el.querySelector('[data-testid="older"]')).toBeNull();
  });

  it('filters by search text and by rating', () => {
    const fixture = start(recommendationOverview());
    const el: HTMLElement = fixture.nativeElement;
    const search = el.querySelector('[data-testid="search"]') as HTMLInputElement;

    search.value = 'doanh thu';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="ticker-BBB"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="ticker-AAA"]')).toBeNull();

    search.value = '';
    search.dispatchEvent(new Event('input'));
    const select = el.querySelector('[data-testid="rating-filter"]') as HTMLSelectElement;
    expect([...select.options].map((o) => o.value)).toEqual(['', 'Chờ mua', 'Nắm giữ', 'Theo dõi']);
    select.value = 'Chờ mua';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="ticker-AAA"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="ticker-BBB"]')).toBeNull();
    expect(el.querySelector('[data-testid="older"]')).toBeNull();

    search.value = 'zzz';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="no-match"]')).not.toBeNull();
    (el.querySelector('[data-testid="no-match"] button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="ticker-BBB"]')).not.toBeNull();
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
