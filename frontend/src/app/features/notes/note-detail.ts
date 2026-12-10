import { DatePipe } from '@angular/common';
import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';

import { errorMessage } from '../../core/api/error-message';
import { NoteApiService } from '../../core/api/note-api.service';
import { NoteDetail } from '../../core/models/note.model';
import { Alert } from '../../shared/components/alert';
import { IndexStatus } from '../../shared/components/index-status';
import { SourceTypeTag } from '../../shared/components/source-type-tag';
import { NOTE_KIND_LABELS } from './note-list';

/** One personal note as plain-text sections (never rendered as HTML), with its index state. */
@Component({
  selector: 'app-note-detail',
  imports: [DatePipe, RouterLink, Alert, IndexStatus, SourceTypeTag],
  template: `
    <a class="link back-link" routerLink="/notes" i18n="@@notes.back">← All notes</a>
    @if (error(); as message) {
      <app-alert kind="error">{{ message }}</app-alert>
    }
    @if (note(); as n) {
      <section class="page-header">
        <div>
          <h1 class="page-title">{{ n.title }}</h1>
          <p class="page-subtitle">
            <app-source-type-tag type="NOTE" />
            {{ ' ' }}{{ kindLabels[n.kind] }}
            @if (n.ticker) { · <span class="tag">{{ n.ticker }}</span> }
            @if (n.noteDate) { · <ng-container i18n="@@notes.latestEntry">latest entry {{ n.noteDate | date: 'mediumDate' }}</ng-container> }
            · <ng-container i18n="@@notes.updated">updated {{ n.updatedAt | date: 'medium' }}</ng-container>
          </p>
        </div>
      </section>
      <p class="muted small" i18n="@@notes.disclaimer">This is your own note. Ratings quoted in it are the brokerage's statements as you copied them, not Investary recommendations.</p>
      <app-index-status sourceType="NOTE" [sourceId]="n.id" />
      <section class="card">
        @for (section of n.sections; track $index) {
          <article class="note-section">
            <h2 class="note-section__label">{{ section.label }}</h2>
            <pre class="note-section__text">{{ section.text }}</pre>
          </article>
        } @empty {
          <p class="muted" i18n="@@notes.noText">This note has no text.</p>
        }
      </section>
    } @else if (!error()) {
      <p class="muted" i18n="@@notes.loadingNote">Loading note…</p>
    }
  `,
})
export class NoteDetailPage {
  private readonly api = inject(NoteApiService);

  readonly id = input.required<string>();
  protected readonly kindLabels = NOTE_KIND_LABELS;
  protected readonly note = signal<NoteDetail | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    effect(() => {
      const id = this.id();
      untracked(() => this.load(id));
    });
  }

  private load(id: string): void {
    this.error.set(null);
    this.note.set(null);
    this.api.get(id).subscribe({
      next: (note) => this.note.set(note),
      error: (err) => this.error.set(errorMessage(err, $localize`:@@notes.error.loadNote:Could not load the note.`)),
    });
  }
}
