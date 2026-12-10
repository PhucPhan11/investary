/** Kind of personal note, from its folder in the notes root (daily/, tickers/, themes/). */
export type NoteKind = 'DAILY' | 'TICKER' | 'THEME';

export const NOTE_KINDS: NoteKind[] = ['DAILY', 'TICKER', 'THEME'];

/** A personal markdown note. The API never returns file paths. */
export interface NoteSummary {
  id: string;
  kind: NoteKind;
  title: string;
  ticker: string | null;
  /** The daily note's date, or the date of the newest dated entry. */
  noteDate: string | null;
  entryCount: number;
  importedAt: string;
  updatedAt: string;
}

/** One section of a note as plain text (never rendered as HTML). */
export interface NoteSection {
  label: string;
  date: string | null;
  text: string;
}

export interface NoteDetail extends NoteSummary {
  sections: NoteSection[];
}

export interface NotesOverview {
  rootFound: boolean;
  total: number;
  byKind: Record<NoteKind, number>;
}

export interface NoteSyncResult {
  rootFound: boolean;
  scanned: number;
  added: number;
  updated: number;
  unchanged: number;
  removed: number;
  skipped: number;
  invalid: number;
}

export interface NoteQuery {
  kind?: NoteKind | '';
  ticker?: string;
  q?: string;
  page?: number;
  size?: number;
}
