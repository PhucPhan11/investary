# ADR 0017 — Personal markdown notes as a separate, labelled knowledge source

## Status

Accepted (Phase 6 / Milestone 3).

## Context

The user keeps an Obsidian-style vault of investment notes built from brokerage newsletters (for example TCBS
"Cơ hội đầu tư"): a note per trading day, an append-only file per ticker and per theme, each entry dated and linked
back to its day, with the user's own decisions in "Quyết định của mình" lines. They wanted this material to become
part of Investary's knowledge base.

Two things make these notes different from Investary's existing sources:

1. They are **derived**: a person (or an assistant) summarised the brokerage material. Investary's rules say research
   data copies values from the source and never invents them, and a brokerage rating must never become Investary's
   recommendation. A summary can paraphrase, drop context or contain mistakes.
2. They are **personal**: they hold the user's own decisions and are not third-party publications.

The original emails can be imported through the Phase 2 pipeline as before; the notes add the user's synthesis and the
history per ticker and theme.

## Decision

- **New module `vault`** (`api / application / domain / persistence / storage / parsing`), depending only on `common`.
  `knowledge` reads it through `VaultQueryService`; nothing else imports it.
- **The files are the originals.** Notes are copied into a configured folder (`INVESTARY_NOTES_ROOT`, dev `data/notes`)
  by `scripts/import-notes.mjs`, and a sync makes `vault_notes` match the folder (content hash, idempotent). The backend
  reads only its own folder, never an arbitrary path from a request. A missing folder never deletes rows.
- **A third source type `NOTE`**, not documents or research items, so that:
  - citations show it as "Your note" with the entry date (`date_basis = NOTE_ENTRY`) and no publisher;
  - the assistant prompt tells the model it is the user's note (rule 10), never a brokerage statement;
  - it can be excluded where only research belongs.
- **Per-entry dates.** Ticker and theme files span months; each `###` entry is a section with its own date, and each
  chunk is stored with that date (`SourceText.sectionDates`). Existing chunking and `IndexVersion.PIPELINE` are unchanged.
- **Excluded from briefs and portfolio intelligence.** Daily briefs report newly arrived research, and impact
  assessments and the portfolio assistant work from brokerage research. Including the user's summaries there would count
  the same evidence twice and blur whose view it is. `ResearchAvailabilityService.available` returns documents and
  emails only; `ResearchMatcher` and `PortfolioAssistantService` search with `SearchFilters.withoutNotes()`.
- **Allowed in the research assistant and notebooks**, labelled. Notebooks hold notes by id (`notebook_sources`,
  `notebook_citations.vault_note_id`).
- **Plain text only.** Markdown is reduced to text when parsed; the UI shows it in `<pre>`, never as HTML. The notes
  API is local-only and never returns paths.
- **Data portability.** `data/notes` is part of backup archives (ADR 0015) and is never committed.

## Consequences

- The schema has a third reference column on `knowledge_sources`, `notebook_sources` and `notebook_citations`, and every
  query that resolved a source id with `coalesce(document_id, source_message_id)` now includes `vault_note_id`.
- A question that names a brokerage does not return notes, because notes have no publisher. A question without a
  brokerage can return both the original and the note; the prompt asks the model to prefer the original when they differ.
- Notes and their originals can both appear in an answer. This is intended: the note is the user's own reading, cited as
  such.
- A changed note is re-indexed only when auto-index is on, or by an explicit index request, as for other sources.

## Alternatives considered

- **Import notes as library documents** (convert to PDF or text): they would be shown as reports, with a filename as
  title and no per-entry dates, and would flow into briefs and assessments as research. Rejected.
- **Read the vault in place** through a configured path: simpler, but outside the backup archive. The user chose
  to copy into `data/`.
- **Parse the notes into research items:** research items are copied from brokerage emails by rules; notes are not
  brokerage text. Rejected.
