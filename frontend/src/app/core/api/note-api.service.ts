import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Page } from '../models/document.model';
import { NoteDetail, NoteQuery, NoteSummary, NoteSyncResult, NotesOverview } from '../models/note.model';

export const NOTES_API = '/api/v1/notes';

/** Personal notes (local-only endpoints). */
@Injectable({ providedIn: 'root' })
export class NoteApiService {
  private readonly http = inject(HttpClient);

  list(query: NoteQuery = {}): Observable<Page<NoteSummary>> {
    let params = new HttpParams().set('page', query.page ?? 0).set('size', query.size ?? 50);
    if (query.kind) {
      params = params.set('kind', query.kind);
    }
    if (query.ticker?.trim()) {
      params = params.set('ticker', query.ticker.trim());
    }
    if (query.q?.trim()) {
      params = params.set('q', query.q.trim());
    }
    return this.http.get<Page<NoteSummary>>(NOTES_API, { params });
  }

  overview(): Observable<NotesOverview> {
    return this.http.get<NotesOverview>(`${NOTES_API}/overview`);
  }

  get(id: string): Observable<NoteDetail> {
    return this.http.get<NoteDetail>(`${NOTES_API}/${encodeURIComponent(id)}`);
  }

  /** Reads the notes folder again: adds new notes, updates changed ones and removes deleted ones. */
  sync(): Observable<NoteSyncResult> {
    return this.http.post<NoteSyncResult>(`${NOTES_API}/sync`, null);
  }
}
