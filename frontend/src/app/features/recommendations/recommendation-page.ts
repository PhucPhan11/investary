import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, LOCALE_ID, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { RecommendationApiService } from '../../core/api/recommendation-api.service';
import { errorMessage } from '../../core/api/error-message';
import { toLanguage } from '../../core/i18n/language';
import { SourceTranslation, sourceTranslation } from '../../core/i18n/research-language';
import { RecommendationEntry, RecommendationOverview, TickerRecommendation } from '../../core/models/recommendation.model';
import { Alert } from '../../shared/components/alert';
import { EmptyState } from '../../shared/components/empty-state';
import { StructuredRecommendation, TextSegment, figureSegments, structureRecommendation } from './recommendation-text';

/** The brokerage whose newsletter recommendations the page shows. */
export const RECOMMENDATION_BROKERAGE = 'TCBS';

/** Fact bullets shown on a card before "Read more". */
export const VISIBLE_FACTS = 3;

/** A latest rating at most this many days before the overview's `asOf` counts as new. */
export const NEW_DAYS = 7;

/**
 * A card's colour: facts about the newsletters (rating changed, how recent), never TCBS's opinion. The first that applies
 * wins: changed, new, current, older.
 */
export type CardStatus = 'changed' | 'new' | 'current' | 'older';

export const CARD_STATUSES: readonly CardStatus[] = ['changed', 'new', 'current', 'older'];

const DAY_MS = 24 * 60 * 60 * 1000;

/** A ticker prepared for its card: the text to show (original or source translation), split for reading. */
interface TickerCard {
  ticker: TickerRecommendation;
  translation: SourceTranslation | null;
  /** Language of the text shown. */
  textLanguage: string | null;
  text: StructuredRecommendation;
  /** The previous entry, when its rating differs from the latest one (exact text compare). */
  previous: RecommendationEntry | null;
  /** Lower-cased, accent-free ticker + text, for the search box. */
  haystack: string;
  status: CardStatus;
}

/**
 * TCBS's stock recommendations, latest per ticker, read from its newsletters by the deterministic research-item rules.
 * The rating and text are TCBS's own statement (third-party opinion), shown verbatim, never Investary advice: the text is
 * only split into sentences and its figures emphasised (`recommendation-text.ts`), and ratings are never mapped to a
 * colour or signal. A translation is shown only when TCBS published it, labelled as such.
 */
@Component({
  selector: 'app-recommendation-page',
  imports: [DatePipe, NgTemplateOutlet, RouterLink, Alert, EmptyState],
  templateUrl: './recommendation-page.html',
})
export class RecommendationPage implements OnInit {
  private readonly api = inject(RecommendationApiService);
  protected readonly language = toLanguage(inject(LOCALE_ID));
  protected readonly visibleFacts = VISIBLE_FACTS;

  protected readonly overview = signal<RecommendationOverview | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly showOlder = signal(false);
  protected readonly query = signal('');
  protected readonly rating = signal('');
  protected readonly status = signal<CardStatus | ''>('');
  protected readonly statuses = CARD_STATUSES;
  private readonly expanded = signal<ReadonlySet<string>>(new Set());
  private readonly readMore = signal<ReadonlySet<string>>(new Set());

  private readonly cards = computed(() => (this.overview()?.tickers ?? []).map((t) => this.card(t)));

  /** Distinct latest ratings exactly as TCBS wrote them, for the rating filter. */
  protected readonly ratings = computed(() =>
    [...new Set(this.cards().map((c) => c.ticker.latest.rating).filter((r): r is string => !!r))].sort((a, b) => a.localeCompare(b)),
  );

  private readonly filtered = computed(() => {
    const words = fold(this.query()).split(' ').filter(Boolean);
    const rating = this.rating();
    const status = this.status();
    return this.cards().filter(
      (c) =>
        (!rating || c.ticker.latest.rating === rating) &&
        (!status || c.status === status) &&
        words.every((w) => c.haystack.includes(w)),
    );
  });

  protected readonly filtering = computed(() => this.query().trim() !== '' || this.rating() !== '' || this.status() !== '');
  protected readonly current = computed(() => this.filtered().filter((c) => c.ticker.current));
  protected readonly older = computed(() => this.filtered().filter((c) => !c.ticker.current));

  ngOnInit(): void {
    this.api.overview(RECOMMENDATION_BROKERAGE).subscribe({
      next: (overview) => {
        this.overview.set(overview);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(errorMessage(err, $localize`:@@recommendations.error.load:Could not load the recommendations.`));
        this.loading.set(false);
      },
    });
  }

  protected segments(sentence: string): TextSegment[] {
    return figureSegments(sentence);
  }

  /** True when an earlier rating differs from the one before it (the next-older entry). */
  protected changedAt(history: RecommendationEntry[], index: number): boolean {
    const older = history[index + 1];
    return !!older && older.rating !== history[index].rating;
  }

  protected clearFilters(): void {
    this.query.set('');
    this.rating.set('');
    this.status.set('');
  }

  protected setStatus(value: string): void {
    this.status.set(CARD_STATUSES.includes(value as CardStatus) ? (value as CardStatus) : '');
  }

  protected isExpanded(ticker: string): boolean {
    return this.expanded().has(ticker);
  }

  protected toggle(ticker: string): void {
    this.expanded.set(toggled(this.expanded(), ticker));
  }

  protected isReadingMore(ticker: string): boolean {
    return this.readMore().has(ticker);
  }

  protected toggleReadMore(ticker: string): void {
    this.readMore.set(toggled(this.readMore(), ticker));
  }

  private card(t: TickerRecommendation): TickerCard {
    const translation = this.translation(t.latest);
    const content = translation?.content ?? t.latest.content;
    const text = structureRecommendation(content, t.ticker, [t.latest.rating, translation?.sourceRecommendation]);
    const before = t.history[1];
    const previous = before && before.rating !== t.latest.rating ? before : null;
    return {
      ticker: t,
      translation,
      textLanguage: translation ? this.language : t.latest.language,
      text,
      previous,
      haystack: fold(`${t.ticker} ${content}`),
      status: previous ? 'changed' : this.isNew(t.latest) ? 'new' : t.current ? 'current' : 'older',
    };
  }

  /** Published at most `NEW_DAYS` before the server's `asOf` (the server clock, not the browser's). */
  private isNew(entry: RecommendationEntry): boolean {
    const asOf = Date.parse(this.overview()?.asOf ?? '');
    const published = Date.parse(entry.publishedAt ?? '');
    return !Number.isNaN(asOf) && !Number.isNaN(published) && asOf - published <= NEW_DAYS * DAY_MS;
  }

  /** The source-published translation of an entry into the UI language, if any. */
  private translation(entry: RecommendationEntry): SourceTranslation | null {
    return sourceTranslation(
      { language: entry.language, structuredData: entry.translations ? { translations: entry.translations } : null },
      this.language,
    );
  }
}

/** Lower case without accents (and đ → d), so "cho mua" finds "Chờ mua". */
function fold(value: string): string {
  return value
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/đ/giu, 'd')
    .toLocaleLowerCase()
    .replace(/\s+/gu, ' ')
    .trim();
}

function toggled(set: ReadonlySet<string>, key: string): ReadonlySet<string> {
  const next = new Set(set);
  if (!next.delete(key)) {
    next.add(key);
  }
  return next;
}
