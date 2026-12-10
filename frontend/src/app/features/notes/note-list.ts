import { DatePipe } from '@angular/common';
import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api/error-message';
import { NoteApiService } from '../../core/api/note-api.service';
import { Page } from '../../core/models/document.model';
import { NOTE_KINDS, NoteKind, NoteSummary, NoteSyncResult, NotesOverview } from '../../core/models/note.model';
import { Alert } from '../../shared/components/alert';
import { EmptyState } from '../../shared/components/empty-state';
import { Pager } from '../../shared/components/pager';

const PAGE_SIZE = 50;
const SEARCH_DEBOUNCE_MS = 300;

export const NOTE_KIND_LABELS: Record<NoteKind, string> = {
  DAILY: $localize`:@@notes.kind.DAILY:Daily`,
  TICKER: $localize`:@@notes.kind.TICKER:Tickers`,
  THEME: $localize`:@@notes.kind.THEME:Themes`,
};

/**
 * Personal notes copied into the notes folder (scripts/import-notes.mjs). They are the user's own notes: searchable and
 * citable by the assistant, always labelled as such, never as brokerage research.
 */
@Component({
  selector: 'app-note-list',
  imports: [DatePipe, RouterLink, Alert, EmptyState, Pager],
  templateUrl: './note-list.html',
})
export class NoteList implements OnInit, OnDestroy {
  private readonly api = inject(NoteApiService);
  private searchTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly kinds = NOTE_KINDS;
  protected readonly kindLabels = NOTE_KIND_LABELS;
  protected readonly page = signal<Page<NoteSummary> | null>(null);
  protected readonly overview = signal<NotesOverview | null>(null);
  protected readonly kind = signal<NoteKind | ''>('');
  protected readonly query = signal('');
  protected readonly loading = signal(true);
  protected readonly syncing = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly result = signal<NoteSyncResult | null>(null);

  ngOnInit(): void {
    this.load(0);
    this.loadOverview();
  }

  ngOnDestroy(): void {
    clearTimeout(this.searchTimer);
  }

  protected selectKind(kind: NoteKind | ''): void {
    this.kind.set(kind);
    this.load(0);
  }

  protected onSearch(value: string): void {
    this.query.set(value);
    clearTimeout(this.searchTimer);
    this.searchTimer = setTimeout(() => this.load(0), SEARCH_DEBOUNCE_MS);
  }

  protected load(pageIndex: number): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.list({ kind: this.kind(), q: this.query(), page: pageIndex, size: PAGE_SIZE }).subscribe({
      next: (page) => {
        this.page.set(page);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(errorMessage(err, $localize`:@@notes.error.load:Could not load notes.`));
        this.loading.set(false);
      },
    });
  }

  protected sync(): void {
    this.syncing.set(true);
    this.error.set(null);
    this.result.set(null);
    this.api.sync().subscribe({
      next: (result) => {
        this.syncing.set(false);
        this.result.set(result);
        this.load(0);
        this.loadOverview();
      },
      error: (err) => {
        this.syncing.set(false);
        this.error.set(errorMessage(err, $localize`:@@notes.error.sync:Could not sync the notes folder.`));
      },
    });
  }

  private loadOverview(): void {
    this.api.overview().subscribe({ next: (overview) => this.overview.set(overview), error: () => this.overview.set(null) });
  }
}
