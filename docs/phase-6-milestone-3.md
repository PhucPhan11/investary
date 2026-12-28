# Phase 6 / Milestone 3 — Personal notes

Your own markdown notes become a third knowledge source next to PDFs and emails. A typical source is an
Obsidian-style vault that you fill from brokerage newsletters: one note per trading day, one append-only file per
ticker, one per theme. The research assistant and notebooks can search and cite these notes, always as **your notes**,
never as brokerage research. Decision record: [ADR 0017](adr/0017-personal-notes-source.md).

## Source of the notes

The notes come from the [second-brain](https://github.com/PhucPhan11/second-brain) repository, folder
[`invest/`](https://github.com/PhucPhan11/second-brain/tree/main/invest):

```
second-brain/invest --import-notes.mjs--> data/notes --Sync notes--> vault_notes --indexing--> knowledge_sources (NOTE)
```

- second-brain holds the originals. Correct a note there and import again; an edit in `data/notes` is overwritten.
- The folder layout and the [note formats](#note-formats) below are a contract between the two repositories: change
  `MarkdownNoteParser` or the import script together with second-brain's `CLAUDE.md`, which describes the same format.
- second-brain reports new or changed notes with an issue in this repository, titled
  "Knowledge update from second-brain (YYYY-MM-DD)". It lists file names and dates only, because this repository is
  public. Close the issue after the import and sync.

## User flow

1. **Copy the notes** into the notes folder (`INVESTARY_NOTES_ROOT`, dev default `data/notes`, git-ignored):

   ```bash
   node scripts/import-notes.mjs <vault>/invest          # shows what would be added, updated, removed
   node scripts/import-notes.mjs <vault>/invest --yes    # copies
   ```

   Only `daily/**/*.md`, `tickers/*.md` and `themes/*.md` are mirrored. Hidden folders, links, files over 2 MB and
   everything else (`reports/index.md`, `data/*.csv`) are left out. Notes gone from the source are removed. The script
   refuses a target that git would track.
2. **Notes → Sync notes** (`POST /api/v1/notes/sync`) reads the folder:
   - new files are added, changed files (by SHA-256) updated, rows whose file is gone removed with their index;
   - a second sync with no file changes writes nothing;
   - if the folder does not exist, nothing is removed (a wrong setting cannot wipe the notes);
   - invalid files (not UTF-8, a `tickers/` file whose name is not a ticker) are counted and skipped.
3. Added and changed notes are queued for indexing (after commit, when auto-index is on). The list shows each note's
   kind, newest entry date and entry count; the detail shows its sections as plain text with its index state.
4. Use them:
   - **Research assistant:** all sources, or the **Your notes** filter.
   - **Notebooks:** the **Your notes** tab of the source picker, or a filter with type *Your notes*.

## Note formats

| Folder | Kind | Sections | Dates |
|---|---|---|---|
| `daily/YYYY/MM/YYYY-MM-DD.md` | `DAILY` | one per `##` heading | front matter `date:`, else the file name |
| `tickers/<TICKER>.md` | `TICKER` (ticker from the file name) | one per `###` (or `##`) entry heading | the first `YYYY-MM-DD` in the heading |
| `themes/<kebab-case>.md` | `THEME` | one per `###` (or `##`) entry heading | the first `YYYY-MM-DD` in the heading |

- The title is the first `#` heading. Text before the first section is an undated "Giới thiệu" section.
- Cleaning: wikilinks `[[path|alias]]` become the alias (or the last path segment), links keep their text, bold,
  inline-code marks, HTML comments and rules are removed. Nothing is rendered as HTML.
- An empty "Quyết định của mình" placeholder (a heading or line with nothing after it) is dropped. A filled one
  stays: it is your decision, and the assistant reads it as part of your note.

## Indexing and search

- Source type `NOTE`, one `knowledge_sources` row per note. One segment per block (a list item with its sub-items);
  the section label is the entry heading, e.g. `2026-12-07: VCB chào bán riêng lẻ`.
- Each chunk takes the date of its entry (`date_basis = NOTE_ENTRY`), so date filters and "newest first" work per
  entry, not per file. Ticker notes set `source_ticker`; tickers in the text are detected as for other sources.
- No brokerage: a question that names a brokerage searches that brokerage's reports and emails, and falls back to all
  sources only when none of them has evidence.
- `IndexVersion.PIPELINE` is unchanged: no existing chunk text changes.

## Rules

- Notes are the user's derived text. The assistant prompt marks them `type="personal note"` (rule 10): write
  "Theo ghi chú của bạn", never attribute them to a brokerage, never treat them as a recommendation, and prefer the
  original report or email when they differ. Notebook notes label them "Ghi chú của bạn".
- Notes are excluded from:
  - daily briefs (`ResearchAvailabilityService.available` returns documents and emails only): your notes are not
    newly arrived research;
  - portfolio research matching, impact assessments and the portfolio assistant (`SearchFilters.withoutNotes`).
- The notes API is local-only (`LocalOnlyRequestFilter`) and never returns the notes folder or file paths.
- Logs contain ids and counts only, never note text.
- Notes are personal data: `data/notes` is git-ignored, included in backup archives (`notes/`), and never committed or
  graphified.

## Data (V12)

| Table / column | Purpose |
|---|---|
| `vault_notes` | relative path (internal sync key, unique), kind, title, ticker, newest entry date, markdown content, SHA-256, entry count |
| `knowledge_sources.vault_note_id` | the note of a `NOTE` source; `ON DELETE CASCADE`; type and reference checks extended |
| `knowledge_chunks.date_basis` | allows `NOTE_ENTRY` |
| `notebook_sources.vault_note_id` | a note in a notebook; exactly one reference per row; `ON DELETE CASCADE` |
| `notebook_citations.vault_note_id` | citation copy of a note; `ON DELETE SET NULL`; type check allows `NOTE` |

`brief_sources` and `research_workflows` are unchanged: they never hold notes.

## API

| Method | Path | Result |
|---|---|---|
| `GET` | `/api/v1/notes?kind=&ticker=&q=&page=&size=` | page of notes, newest entry first |
| `GET` | `/api/v1/notes/overview` | `{rootFound, total, byKind}` |
| `GET` | `/api/v1/notes/{id}` | note with plain-text sections · `404 VAULT_NOTE_NOT_FOUND` |
| `POST` | `/api/v1/notes/sync` | `{rootFound, scanned, added, updated, unchanged, removed, skipped, invalid}` |
| `POST` / `GET` | `/api/v1/knowledge/index/notes/{id}` · `/api/v1/knowledge/notes/{id}` | index a note · its index state |
| `POST` | `/api/v1/notebooks/{id}/sources` | also accepts `noteIds` |

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `INVESTARY_NOTES_ROOT` | dev `data/notes`, otherwise `~/.investary/notes` | notes folder |
| `INVESTARY_NOTES_MAX_FILE_SIZE` | `2MB` | larger files are skipped by a sync |

## Tests

- `MarkdownNoteParserTest`: section splitting per kind, entry dates, wikilinks and links, decision placeholders,
  front matter, rejected paths.
- `VaultSyncServiceTest`: a missing folder removes nothing.
- `VaultIntegrationTest` (Testcontainers, fake models, synthetic fixtures in `src/test/resources/notes`): sync
  add/update/remove and idempotency, no paths in responses, NOTE indexing with per-entry dates, exclusion from
  portfolio research and briefs, re-indexing of changed notes, removal from the index, a notebook over notes with
  `personal note` sources and citations that stay (unavailable) after the note is deleted.
- Frontend: `note-list.spec.ts` (list, kind filter, sync result, missing folder), `source-type-tag.spec.ts`,
  `notebook-detail.spec.ts` (notes tab of the source picker).

## Not in scope

- Parsing `reports/index.md` or the market CSV of a vault.
- Watching the vault folder: re-run the script and sync.
- Editing notes in Investary. The files stay the originals; the database rows are derived.
