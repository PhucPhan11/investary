import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AllocationApiService } from '../../core/api/allocation-api.service';
import { errorMessage } from '../../core/api/error-message';
import { AllocationOverview, AllocationRescanResult } from '../../core/models/allocation.model';
import { Alert } from '../../shared/components/alert';
import { EmptyState } from '../../shared/components/empty-state';
import { SplitBar } from '../../shared/components/split-bar';

/** The brokerage whose weekly allocation report Investary reads (ADR 0018). */
export const ALLOCATION_BROKERAGE = 'TCBS';

/**
 * TCBS's weekly cash / stock allocation recommendation and its history. The figures are copied from TCBS's reports
 * (third-party opinion), never Investary advice. Weeks without a report in the library come from the history chart
 * printed in a later report and are labelled as such.
 */
@Component({
  selector: 'app-allocation-page',
  imports: [DatePipe, DecimalPipe, RouterLink, Alert, EmptyState, SplitBar],
  templateUrl: './allocation-page.html',
})
export class AllocationPage implements OnInit {
  private readonly api = inject(AllocationApiService);

  protected readonly overview = signal<AllocationOverview | null>(null);
  protected readonly loading = signal(true);
  protected readonly rescanning = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly result = signal<AllocationRescanResult | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected rescan(): void {
    this.rescanning.set(true);
    this.error.set(null);
    this.result.set(null);
    this.api.rescan().subscribe({
      next: (result) => {
        this.rescanning.set(false);
        this.result.set(result);
        this.load();
      },
      error: (err) => {
        this.rescanning.set(false);
        this.error.set(errorMessage(err, $localize`:@@allocation.error.rescan:Could not scan the library.`));
      },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.overview(ALLOCATION_BROKERAGE).subscribe({
      next: (overview) => {
        this.overview.set(overview);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(errorMessage(err, $localize`:@@allocation.error.load:Could not load the allocation recommendations.`));
        this.loading.set(false);
      },
    });
  }
}
