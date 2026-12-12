import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, LOCALE_ID, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { RecommendationApiService } from '../../core/api/recommendation-api.service';
import { errorMessage } from '../../core/api/error-message';
import { toLanguage } from '../../core/i18n/language';
import { SourceTranslation, sourceTranslation } from '../../core/i18n/research-language';
import { RecommendationEntry, RecommendationOverview } from '../../core/models/recommendation.model';
import { Alert } from '../../shared/components/alert';
import { EmptyState } from '../../shared/components/empty-state';

/** The brokerage whose newsletter recommendations the page shows. */
export const RECOMMENDATION_BROKERAGE = 'TCBS';

/**
 * TCBS's stock recommendations, latest per ticker, read from its newsletters by the deterministic research-item rules.
 * The rating and text are TCBS's own statement (third-party opinion), shown verbatim, never Investary advice. A translation
 * is shown only when TCBS published it, labelled as such.
 */
@Component({
  selector: 'app-recommendation-page',
  imports: [DatePipe, NgTemplateOutlet, RouterLink, Alert, EmptyState],
  templateUrl: './recommendation-page.html',
})
export class RecommendationPage implements OnInit {
  private readonly api = inject(RecommendationApiService);
  protected readonly language = toLanguage(inject(LOCALE_ID));

  protected readonly overview = signal<RecommendationOverview | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly showOlder = signal(false);
  private readonly expanded = signal<ReadonlySet<string>>(new Set());

  protected readonly current = computed(() => (this.overview()?.tickers ?? []).filter((t) => t.current));
  protected readonly older = computed(() => (this.overview()?.tickers ?? []).filter((t) => !t.current));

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

  /** The source-published translation of an entry into the UI language, if any. */
  protected translation(entry: RecommendationEntry): SourceTranslation | null {
    return sourceTranslation(
      { language: entry.language, structuredData: entry.translations ? { translations: entry.translations } : null },
      this.language,
    );
  }

  protected isExpanded(ticker: string): boolean {
    return this.expanded().has(ticker);
  }

  protected toggle(ticker: string): void {
    const next = new Set(this.expanded());
    if (!next.delete(ticker)) {
      next.add(ticker);
    }
    this.expanded.set(next);
  }
}
