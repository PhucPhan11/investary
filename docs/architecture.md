# Investary architecture

## Style

Investary is a **modular monolith**: a single Spring Boot application whose code is organised by
business capability, plus an Angular single-page app. See [ADR 0001](adr/0001-modular-monolith.md).

```
Browser (Angular SPA) ──/api/v1──▶ Spring Boot backend ──JDBC──▶ PostgreSQL + pgvector (metadata, derived data, chunks/vectors)
                                       │      │
                                       │      └─filesystem──▶ document store (original PDFs)
                                       │                      email store    (original EML files)
                                       ├─HTTPS (allowlisted, background jobs)──▶ brokerage websites
                                       ├─HTTPS (OAuth 2.0, read-only Gmail API, polling)──▶ Google
                                       └─HTTP (Spring AI, configurable)──▶ AI provider (default: local Ollama)
```

## Backend modules

| Module | Since | Responsibility |
|--------|-------|----------------|
| `document` | Phase 1 | Store, list, download and delete research PDFs (the document library) |
| `email` | Phase 2 | Import EML files, parse MIME, normalize and sanitize content, keep originals |
| `research` | Phase 2 | Link classification, secure report downloads and jobs, research items, message↔document provenance; brokerage cash / stock allocation read from weekly reports (`research.allocation`, ADR 0018); stock recommendations per ticker (ADR 0019) |
| `knowledge` | Phase 3 | Text extraction, chunking, embeddings, index jobs, hybrid search, RAG assistant with validated citations |
| `common` | Phase 1 | Error handling (RFC 9457), file store, transaction helpers, CORS, shared web types |
| `investor` | Phase 4 | Investor profile and goals (self-declared) |
| `portfolio` | Phase 4 | Instruments, manual prices, portfolios, transactions; holdings, valuation and allocation computed on read |
| `intelligence` | Phase 4, 5 / M3 | Research matching, deterministic analysis, impact assessments, portfolio-aware assistant (read-only); daily briefs, their job queue and scheduler (M3) |
| `journal` | Phase 6 / M1 | Investment decision journal: decisions and lifecycle, immutable portfolio/investor snapshots, evidence copies, links to portfolio transactions, append-only revisions |
| `vault` | Phase 6 / M3 | Personal markdown notes: read the notes folder (sync by content hash), parse daily/ticker/theme notes into dated plain-text sections, read API; publishes `NotesChangedEvent` |
| `notebook` | Phase 6 / M2 | Research notebooks: a fixed set of documents, emails and personal notes, chat over only those sources with history, generated notes (summary, consensus, timeline, FAQ) on a token-guarded queue, citation copies |
| `automation` | Phase 5 / M1, M2, M4 | Gmail OAuth connection (encrypted refresh token), brokerage source rules, Gmail sync (runs, cursor, message mapping), local-only filter; research workflows and the automation job queue (M2); Automation Center overview, settings API, AI usage report and in-app notifications (M4) |

### Dependency direction

```
intelligence ──▶ knowledge ──▶ email ──▶ research ──▶ document ──▶ common
     │                          └────────────────────────▲              ▲
     ├──────▶ portfolio ─────────────────────────────────────────────────┤
     └──────▶ investor ──────────────────────────────────────────────────┘
```

- `automation` imports Gmail mail only through `EmailImportService.importRaw` (Phase 2 import unchanged). Its
  research workflows (M2) call the `application` services of `email`, `research`, `knowledge`,
  `intelligence` and `document`. Nothing imports `automation`; the owning modules notify it with events
  published after commit (`EmailImportedEvent`, `DocumentUploadedEvent`, `ReportDownloadedEvent`, and from
  `intelligence` `BriefGeneratedEvent`, `BriefJobFailedEvent`, `ImpactAssessmentCreatedEvent` for notifications).
- Runtime settings (M4) live in `common.settings` (`RuntimeSettings`, `SettingsStore`, `app_settings`). Each owning
  module declares its fields with a `SettingsContributor` and reads them through its own effective-settings class
  (`AutomationSettings`, `BriefSettings`, `AiSettings`) that falls back to its `@ConfigurationProperties`.
- `journal` (Phase 6 / M1) reads `portfolio` and `investor` only through `PortfolioQueryService` /
  `InvestorQueryService` (enforced by `ArchitectureTest`, like `intelligence`), and looks up evidence through
  `DocumentService`, `EmailQueryService`, `ResearchQueryService`, `ChunkLookupService` and
  `ImpactAssessmentService.view`. Nothing imports `journal`; deleted sources reach it only through
  `ON DELETE SET NULL` foreign keys.
- `notebook` (Phase 6 / M2) uses `knowledge` (scoped `HybridSearchService` via `SearchFilters.scopedTo`,
  `ResearchAssistantService` with prior turns, `ResearchAvailabilityService.describe` / `matching` / `chunks`,
  `ChunkLookupService`, `ChatGateway`, `CitationValidator`, `TradingLanguage`) and `ResearchQueryService.recommendations`.
  It never imports `portfolio`, `investor` or `intelligence`, and nothing imports `notebook`.
- `vault` (Phase 6 / M3) depends only on `common`. `knowledge` reads notes through `VaultQueryService` (and the
  `vault.parsing` records) to index them as source type `NOTE`, and listens to `NotesChangedEvent` (published after
  commit) to re-queue changed notes. Deleted notes leave the index by `ON DELETE CASCADE`. Notebooks hold notes by id
  only; they never import `vault`.
- `investor` and `portfolio` depend only on `common`. `intelligence` uses `knowledge` search/assistant
  building blocks, `research.link.Keywords` for text folding, and only the **read** services
  `PortfolioQueryService` / `InvestorQueryService` (enforced by `ArchitectureTest`), so AI output can
  never change portfolio data. Nothing imports `intelligence`.

- `knowledge` reads sources only through `DocumentService` and `EmailQueryService` (plus the Phase 2
  `ContentAnalyzer`). Nothing imports `knowledge`: new sources are discovered by the index worker
  (`trackMissing`), and deletions are handled by `ON DELETE CASCADE` from `document` / `source_messages`.
- Its SQL read models (`trackMissing`, status counts, the sender join in search) read the `document` and
  `source_messages` tables directly; it never writes them.

- `email` hands parsed content to `research` (`ResearchIngestionService`, using research's own input
  types) and stores PDF attachments through `document`.
- `research` stores downloaded reports through `document` (`DocumentService.upload`), and reads document
  metadata for provenance views.
- `document` knows nothing about emails. When a document is deleted it publishes a
  `DocumentDeletedEvent`; `research` listens and detaches its links.
- Research tables reference emails by id (foreign keys in the database, no cross-module JPA relations).

### Layering inside a module

```
api/          HTTP only: controllers, request/response DTOs
application/  use cases and business rules (transactions live here)
domain/       entities and value types
persistence/  Spring Data repositories, specifications, JDBC queries
storage/      file storage adapters (local filesystem today, S3 later)
parsing/      (email) MIME and HTML processing; pure, no I/O
```

Rules:

- Controllers never expose JPA entities or storage keys.
- Only `application` coordinates persistence, storage and other modules.
- Other modules call a module's `application` services, not its `persistence` or `storage` packages.

## Data ownership

| Data | Authoritative | Derived (regenerable) |
|------|---------------|-----------------------|
| Research PDFs | file in the document store | `document` row (checksum, size, metadata) |
| Emails | original `.eml` in the email store | `source_messages` content columns, `source_links`, `research_items`, attachment metadata |
| Provenance | `message_documents` (which email produced which document, and how) | — |
| Knowledge base | — | `knowledge_sources`, `knowledge_chunks` (text, vectors); rebuildable with `POST /knowledge/reindex {"scope":"ALL"}` |

See [ADR 0003](adr/0003-preserve-original-eml.md).

## Document upload flow (Phase 1)

1. The controller binds the multipart `file` and the optional metadata, and validates the metadata.
2. `DocumentService` checks the `%PDF-` signature and computes SHA-256 and size.
3. If the checksum already exists → `DuplicateDocumentException` (409), and nothing is written.
4. The file is written to `.tmp`, then atomically moved to `<root>/<uuid>.pdf`.
5. Metadata is inserted. If the insert fails, the file is deleted; a concurrent duplicate is reported as 409.

Delete: the row is removed in a transaction (after publishing `DocumentDeletedEvent`), and the file is
deleted after commit.

## Email import flow (Phase 2)

1. Check type and size, then reject a re-import of identical bytes (SHA-256 → 409).
2. `EmlParser` (Angus Mail, lenient) → headers, html/text bodies, attachments, and a list of
   non-fatal problems. Input without email headers → 400.
3. `ContentAnalyzer` → reading-order blocks (heading level, section path, bold lead, language),
   normalized text, and deduplicated links with tracker URLs unwrapped.
4. Store the original EML. Then, in one transaction, insert the message, attachment metadata, and the
   research data (links classified by `LinkClassifier`, items from `ResearchItemExtractor`). The file is
   removed if the transaction fails.
5. After commit, import PDF attachments through `DocumentService` and record `ATTACHMENT` provenance.

## Report download flow (Phase 2)

```
user ─POST download─▶ DownloadRequestService ──(UrlPolicy precheck, row lock)──▶ download_jobs: PENDING
                                                                                   │
DownloadJobWorker (poll, SKIP LOCKED claim, lease) ─▶ DownloadJobProcessor ─▶ ReportDownloader
        │                                                                   (policy per hop, DNS check,
        │                                                                    timeouts, size cap, %PDF-)
        └─▶ DocumentService.upload (duplicate → existing id) ─▶ link DOWNLOADED + message_documents
```

Failures are classified as `BLOCKED` / `PERMANENT` (fail now) or `TRANSIENT` (retry with backoff).
See [ADR 0004](adr/0004-report-download-policy.md).

## Knowledge base and assistant (Phase 3)

```
KnowledgeIndexWorker ─ trackMissing (auto-index/backfill) ─ claim (SKIP LOCKED + token)
  └─ KnowledgeIndexProcessor: SourceLoader → PdfTextExtractor | EmailTextExtractor → TextChunker
       → EmbeddingService (reuse by hash, batches, dims check) → KnowledgeChunkStore.replace (one tx)
POST /research/ask ─ HybridSearchService (pgvector + full text + tickers, RRF, per-brokerage)
  │   query embedding: one attempt, no retry; on failure lexical-only (Mode.LEXICAL_ONLY) and query embeddings
  │   paused for investary.knowledge.embedding.down-backoff (indexing ignores the pause)
  └─ PromptBuilder (S1..Sn, untrusted <source>) → ChatModel → CitationValidator → citations from chunks
```

Details, evaluation and limitations: [phase-3-implementation.md](phase-3-implementation.md),
[ADR 0005](adr/0005-spring-ai-models-own-vector-schema.md), [ADR 0006](adr/0006-citation-integrity.md).

## Portfolios and portfolio intelligence (Phase 4)

```
transactions ─ HoldingCalculator (weighted average, chronological replay, DECIMAL128)
             └ PortfolioValuator + latest manual prices → holdings, summary, allocation (cost vs market value)
POST /intelligence/portfolios/{id}/impact-assessments
  └ PortfolioQueryService.snapshot → ResearchMatcher (HybridSearchService per holding: ticker, name, market)
       → deterministic categories → [ChatGateway + PromptBuilder.sources, if configured]
       → category allowed? CitationValidator against that holding's sources → save snapshot + evidence hashes
GET  …/impact-assessments/{id} → stale if holdings hash or cited chunk hashes changed
POST /intelligence/ask (portfolioId required) → profile, goals, facts + Phase 3 retrieval → validated answer
```

Details: [phase-4-implementation.md](phase-4-implementation.md),
[ADR 0007](adr/0007-portfolio-accounting.md), [ADR 0008](adr/0008-read-only-portfolio-intelligence.md).

## Gmail integration and sync (Phase 5 / Milestone 1)

```
POST /integrations/gmail/connect ─ OAuthStateStore (state, PKCE, cookie binding) ─▶ Google consent
GET  /integrations/gmail/callback ─ state + cookie ─ token exchange ─ scope/refresh-token checks
     ─ users.getProfile ─ TokenCipher (AES-GCM) ─ gmail_accounts CONNECTED
POST /integrations/gmail/sync | GmailSyncScheduler ─ lease on gmail_accounts (token) ─ GmailSyncRunner
     INITIAL/RECOVERY: messages.list per enabled rule (from:… after:…)   INCREMENTAL: history.list(cursor)
     ─ metadata ─ SenderVerifier (From addr-spec, Gmail dmarc) ─ RuleMatcher ─ raw ─ EmailImportService.importRaw
     ─ gmail_messages (dedup key) ─ token-guarded cursor checkpoint ─ gmail_sync_runs
```

Details: [phase-5-milestone-1.md](phase-5-milestone-1.md), [ADR 0009](adr/0009-gmail-oauth-and-sync.md).

## Automated research processing (Phase 5 / Milestone 2)

```
EmailImportedEvent | DocumentUploadedEvent(LIBRARY) | reconcile | POST /automation/workflows/{id}/process
  -> research_workflows + workflow_stages + PREPARE job (idempotent per source)
AutomationJobWorker (SKIP LOCKED claims, claim token, lease, bounded pool)
  PREPARE   - reads import results (parsing, links, research items)
  DOWNLOADS - Gmail rule with auto download? - DownloadRequestService - wait for DownloadJobWorker
  INDEX     - KnowledgeIndexService.request (only untracked/failed/stale) - wait for KnowledgeIndexWorker
  MATCH     - tickers from chunks/items/links - SourceRelevanceService (holdings, no AI) - matches
  ASSESS    - per matched portfolio, daily cap - ImpactAssessmentService.createForSource (unique trigger)
ReportDownloadedEvent -> re-opens INDEX -> MATCH -> ASSESS for the email's workflow
```

Handlers run without a transaction; results are applied in one token-guarded transaction. Transient failures
are retried with exponential backoff and jitter; permanent ones fail the job, which can be retried manually.
`AiConcurrencyLimits` bounds concurrent chat and embedding calls for the whole application.

Details: [phase-5-milestone-2.md](phase-5-milestone-2.md), [ADR 0010](adr/0010-research-workflow-orchestration.md).

## Daily investment brief (Phase 5 / Milestone 3)

```
BriefJobWorker.poll (every 30s)
  BriefScheduler.enqueueDue  - latest cron fire in the brief zone, within the catch-up window
                             - one SCHEDULED job per portfolio, key scheduled:{scope}:{periodEnd}:{config} (insert once)
  POST /briefs/generate | /briefs/{id}/regenerate - MANUAL / REGENERATION jobs (re-openable keys)
  brief_jobs claim (SKIP LOCKED, claim token, lease) -> BriefJobProcessor
    BriefGenerator (no transaction)
      BriefEvidenceCollector  - ResearchAvailabilityService: sources first indexed in [start, end), pending sources
                              - dedup (email folded into its new PDF), relevance to holdings, ranking, S1..Sn chunks
                              - holdings snapshot, assessments of the period, profile and goals
      input fingerprint       - unchanged vs latest revision -> UNCHANGED (no model call)
      ChatGateway (optional)  - one call, shared AiConcurrencyLimits; BriefPrompts (<source> elements)
      BriefValidator          - CitationValidator per item, allowed labels only, trading language dropped
      BriefComposer           - deterministic sections, limitations, citations from stored chunks
    one token-guarded transaction: briefs (new revision) + brief_sources, job SUCCEEDED
```

Briefs live in `intelligence` (ADR 0011): they need exactly its dependencies and helpers, and only read
portfolio and investor data through `*QueryService`. The knowledge module adds `ResearchAvailabilityService`
and `knowledge_sources.first_indexed_at`.

Details: [phase-5-milestone-3.md](phase-5-milestone-3.md), [ADR 0011](adr/0011-daily-brief-in-intelligence.md).

## Automation Center and notifications (Phase 5 / Milestone 4)

```
Angular /automation (overview, sources, jobs, settings, usage) + header bell + /notifications
  GET /automation/overview   AutomationOverviewService: GmailSyncService.status, AutomationStatsStore counts,
                             BriefService.stats, SystemHealth (worker heartbeats, failures, stale jobs, models)
  /automation/settings       RuntimeSettings (common) <- SettingsContributor fields of automation, intelligence, knowledge
                             app_settings overrides; AiSettings resizes AiConcurrencyLimits on SettingsChangedEvent
  /automation/jobs           AutomationJobQueue (filters, attempts via automation_job_attempts), RetryPolicy
  /automation/usage          AiUsageService (ai_usage_daily, recorded by ChatGateway / EmbeddingService) + counts
  /notifications             NotificationService <- NotificationTriggers <- workflow MATCH / FAILED, Gmail run end,
                             intelligence events (after commit); NotificationRules decide; unique dedup_key
```

Settings are read per use (5 s cache, dropped on write), so changes apply without a restart, except worker pool
sizes. Notification rules are deterministic and never call a model. Details:
[phase-5-milestone-4.md](phase-5-milestone-4.md), [ADR 0012](adr/0012-runtime-settings-and-notifications.md).

## Decision journal (Phase 6 / Milestone 1)

```
Angular /journal (list, form, detail)
  /api/v1/decisions          DecisionController -> DecisionService (writes) / DecisionQueryService (reads)
    finalize                 DecisionSnapshotFactory <- PortfolioQueryService.snapshot + allocation + prices,
                             InvestorQueryService.profile + goals  ->  decision_portfolio_snapshots (JSONB, once)
    evidence                 EvidenceResolver -> DocumentService / EmailQueryService / ResearchQueryService /
                             ChunkLookupService.chunk / ImpactAssessmentService.view  ->  decision_evidence (copies)
    transactions             PortfolioQueryService.transactions(ids)  ->  decision_transaction_links (copies)
    every write              expectedVersion check + JPA @Version  ->  decision_revisions (diff, append-only)
```

The journal only reads portfolio data; transactions remain the financial source of truth and are never created
or inferred. A database trigger rejects updates and deletes of revisions and snapshots (they disappear only with
their decision, which no API deletes). Details: [phase-6-milestone-1.md](phase-6-milestone-1.md),
[ADR 0013](adr/0013-decision-journal.md).

## Research notebooks (Phase 6 / Milestone 2)

```
Angular /notebooks (list), /notebooks/:id (sources, chat, notes)
  /api/v1/notebooks         NotebookController -> NotebookService (notebooks, sources; filter resolved once)
    ask                      NotebookChatService -> ResearchAssistantService.ask(question, scoped filters, prior turns)
                             -> notebook_messages + notebook_citations (one transaction, after the model call)
    notes                    NoteService (fingerprint, reuse, daily cap) -> notebook_notes (PENDING)
                             NoteWorker -> NoteJobProcessor: NoteEvidenceCollector (Java) -> NotePrompts -> ChatGateway
                             -> NoteComposer (CitationValidator per item, TradingLanguage, stored ratings)
                             -> token-guarded complete + notebook_citations
```

Retrieval and evidence never leave the notebook's sources; history is context in `<previous_turn>`, never
evidence. Details: [phase-6-milestone-2.md](phase-6-milestone-2.md), [ADR 0016](adr/0016-research-notebooks.md).

## Brokerage cash / stock allocation (ADR 0018)

```
DocumentUploadedEvent (any origin) -> research AllocationService.extract(documentId)
  DocumentService.download -> AllocationPageReader (PDFBox, page 1, positioned text)
  -> AllocationReportParser (pure): title -> date, split (labels and/or headline, must agree and add up to 100%),
     stance and summary verbatim, VN-Index line, chart ranges matched to week labels by x-centre
  -> Parsed: AllocationStore.replace (one row per document + history points) · Unparsed / not a report: row removed
POST /api/v1/allocations/rescan (local-only)   every library document again (like POST /knowledge/reindex)
GET  /api/v1/allocations?brokerage=            latest report + weeks: REPORT (own report) wins over CHART (newest
                                               report whose chart covers the week); chartDiffers when they disagree
Angular /allocation, Dashboard card            labelled as the brokerage's opinion, each week linked to its PDF
```

## Brokerage stock recommendations (ADR 0019)

```
GET /api/v1/recommendations?brokerage=TCBS&windowDays=   research RecommendationController
  RecommendationService: research_items (STOCK_RECOMMENDATION, brokerage) grouped by ticker, newest first
  -> rating verbatim (structuredData.sourceRecommendation, else title "TICKER - rating"), source translations
  -> current = newest publishedAt >= now (Clock) - window (investary.research.recommendations.current-window-days)
  -> DocumentService.findByTickers(tickers, brokerage): up to 5 PDFs per ticker
Angular /recommendations                                 current first, older behind a toggle, links to email and PDFs
```

## Personal notes (Phase 6 / Milestone 3)

```
scripts/import-notes.mjs <vault> --yes   mirrors daily/, tickers/, themes/ *.md into data/notes (INVESTARY_NOTES_ROOT)
Angular /notes, /notes/:id
  /api/v1/notes/sync        VaultSyncService: VaultFiles (inside the root, .md only, size cap, no links)
                            -> MarkdownNoteParser -> vault_notes (insert / update by hash / delete gone files)
                            -> after commit NotesChangedEvent -> knowledge NoteIndexListener -> knowledge_sources (NOTE)
  KnowledgeIndexWorker      SourceLoader.noteSource: one segment per block, section = entry label, per-section date
                            -> chunks with date_basis NOTE_ENTRY, brokerage null, source_ticker for ticker notes
  search / assistant        NOTE sources searched with the rest; PromptBuilder type="personal note" (rule 10)
  excluded                  ResearchAvailabilityService.available (briefs), ResearchMatcher and PortfolioAssistantService
                            (SearchFilters.withoutNotes)
```

Notes are the user's own derived text, never brokerage material. Details: [phase-6-milestone-3.md](phase-6-milestone-3.md),
[ADR 0017](adr/0017-personal-notes-source.md).

## Database

Flyway owns the schema (`db/migration`); Hibernate runs with `ddl-auto=validate`. Tests use the same
migrations against real PostgreSQL (Testcontainers). There is no test-only schema. `FlywayUpgradeTest`
checks that a Phase 1 database upgrades without data loss.

In development the file stores, partial downloads and backups live in the git-ignored `data/` folder of the project
(dev-profile defaults in `application-dev.yml`); the database stays in the Docker volume. User data moves between
devices only as a backup archive outside git: `scripts/backup-data.mjs` writes a `pg_dump`
of the database plus both file stores and a manifest; `scripts/restore-data.mjs` replaces them (ADR 0015). This works
because file references in the database are relative storage keys resolved under the configured roots.

| Table | Purpose |
|-------|---------|
| `document` | Library metadata (V1) |
| `source_messages` | Imported emails: immutable header fields, storage key, checksum, derived content, parsing status |
| `source_attachments` | MIME attachment metadata; `document_id` for imported PDFs |
| `source_links` | Original and unwrapped URL, display text, section, language, category, rule, ticker hint, status, error, document |
| `message_documents` | Many-to-many provenance between messages and documents (`ATTACHMENT`, `LINKED_REPORT`) |
| `research_items` | Deterministic research items: type, ticker, original text, `structured_data` jsonb, method, location |
| `download_jobs` | Queue: status, attempts, next attempt, claim token, lease, last error |
| `knowledge_sources` | One per document, email or personal note (V12): index status and reason, index version, content hash, job lease fields (V3) |
| `knowledge_chunks` | Chunk text, page range or section, metadata snapshot (date basis `PUBLISHED`, `EMAIL_SENT` or `NOTE_ENTRY`), tickers, `vector` embedding, model, `tsvector` (V3) |
| `investor_profile`, `investor_goals` | Self-declared profile (single row) and goals (V4) |
| `instruments`, `instrument_prices` | User-entered instruments with aliases; manual price observations with source and date (V4) |
| `portfolios`, `portfolio_transactions` | Portfolios and their BUY/SELL/OPENING_POSITION transactions; the source of truth for holdings (V4) |
| `impact_assessments`, `impact_assessment_items` | Saved assessments: portfolio snapshot and hash, categories, validated summaries, evidence copies with chunk hashes (V5); trigger source, content fingerprint, prompt and index versions (V7) |
| `gmail_accounts` | Gmail connection: status, encrypted refresh token + key id, scopes, history cursor, last sync result, sync lease (V6) |
| `email_source_rules` | Approved brokerage senders (addresses/domains), subject keywords, Gmail query, enabled / auto-import / auto-PDF flags (V6) |
| `gmail_messages` | Handled Gmail messages per account (unique Gmail id), outcome, rule, imported `source_messages` row (V6) |
| `gmail_sync_runs` | Sync history: trigger, mode, status, counters, history ids, error (V6) |
| `workflow_settings` | Activation time; older sources are processed on request only (V7) |
| `research_workflows`, `workflow_stages` | One workflow per email or library document; stage status, reason and counters (V7) |
| `automation_jobs` | Workflow job queue: type, unique idempotency key, status, attempts, wait deadline, lease, safe error, reported tokens (V7) |
| `workflow_portfolio_matches` | Deterministic matches of a workflow's source to portfolio holdings (V7) |
| `knowledge_sources.first_indexed_at` | When a source first became searchable; kept across reindexing (V8) |
| `brief_jobs` | Brief generation queue: trigger, scope, period, zone, unique idempotency key, status, attempts, lease, outcome, brief id, safe error, reported tokens (V8) |
| `briefs` | Immutable brief revisions: scope, period, zone, business date, status, research state, content (JSON sections), limitations, AI status/model, prompt/index/config versions, input fingerprint, portfolio snapshot and hash, revision chain; unique per scheduled scope + period + config and per chain revision (V8) |
| `brief_sources` | Sources of a brief: role (cited, included, pending, omitted), label, chunk id and hash, publication / sent / import / index dates, page or section, excerpt, relevance, flags (V8) |
| `app_settings` | Runtime setting overrides, one JSON object per section with a version (V9) |
| `notifications` | In-app notifications: type, priority, title, message, related entity, portfolio, unique deduplication key, read time (V9) |
| `automation_job_attempts` | Attempt history of automation jobs: claim, result, safe error, manual retries (V9) |
| `ai_usage_daily` | AI provider requests, failures and provider-reported tokens per day, operation, purpose and model (V9) |
| `investment_decisions` | Decisions: type, status, dates, reasoning, intended figures (notes only), copied portfolio name and symbol, lifecycle timestamps, optimistic-lock version (V10) |
| `decision_portfolio_snapshots` | Portfolio and investor snapshot written once at finalization (JSONB, append-only trigger) (V10) |
| `decision_evidence` | Attached sources: kind, role, one SET NULL reference per kind, original id, copied title/publisher/date/location/excerpt, soft removal (V10) |
| `decision_transaction_links` | Links to portfolio transactions (SET NULL) with the trade facts copied at link time, soft removal (V10) |
| `decision_revisions` | Append-only audit trail: sequence, kind, reason, status after, JSON diff (V10) |
| `notebooks` | Research notebooks: title, description, optimistic-lock version (V11) |
| `notebook_sources` | One document, email (V11) or personal note (V12) per row, removed with the source |
| `notebook_messages` | Chat turns: role, text, evidence status, warnings, model (V11) |
| `notebook_notes` | Generated notes and their jobs in one row: kind, ticker, status, fingerprint, claim token, attempts, content JSON, limitations (V11) |
| `notebook_citations` | Citation copies of a message or note; source reference SET NULL on delete (V11; `vault_note_id` V12) |
| `vault_notes` | Personal notes: relative path (internal sync key), kind, title, ticker, newest entry date, markdown content, SHA-256, entry count (V12) |
| `allocation_recommendations` | One brokerage cash / stock split per allocation report: report date, stance and summary as printed, stock and cash ranges (sum CHECKs), VN-Index line, extraction method; cascade on document delete (V13) |
| `allocation_history_points` | The report's own history chart: week date and stock range per week (V13) |

## Frontend

```
src/app/
  core/       API services (documents, emails), models, error mapping, i18n helpers (language switch, research language)
  shared/     alert, empty state, pager, status badge, pipes, index status, workflow status, notification bell
  layout/     application shell
  features/   dashboard · documents (library, detail) · emails (inbox, import panel, detail) · assistant
              · portfolio (list, dashboard, transaction form, research insights) · investor (profile, goals)
              · automation (Automation Center: overview, sources, jobs, settings, AI usage) · briefs (list, detail)
              · notifications · journal (decision list, form, detail) · notebooks (list, detail) · notes (list, detail)
```

- Standalone components with signals; no state library and no UI component library.
- The Angular dev server proxies `/api` to the backend, so the browser sees a single origin.
- Email HTML is never bound into the Angular DOM. The safe preview loads from the backend's sanitized
  endpoint into an `<iframe sandbox>` without scripts or same-origin access.
- **Languages (ADR 0014):** build-time i18n with `@angular/localize`. English is the source locale in the code;
  Vietnamese (`src/locale/messages.vi.xlf`) is the default. One build per language (`browser/vi`, `browser/en`);
  in development Vietnamese runs on 4200 and English on 4201, and the header switch links to the same route on the
  other build (`core/i18n/language.ts`). Only interface text is translated; research content keeps its source
  language, and the email page prefers items in the UI language and source-provided translations
  (`core/i18n/research-language.ts`) without ever machine-translating.

## Configuration and profiles

- `application.yml`: production-safe defaults. No CORS, ECS JSON logs, DB password only from the
  environment, strict download policy.
- `application-dev.yml`: activated by `./mvnw spring-boot:run`. Imports `infrastructure/.env`, allows
  the Angular origin, enables plain-text debug logs.
- `src/test/resources/application.properties`: test storage under the temp dir; download and knowledge
  workers are off unless a test enables them; AI providers are `none` (tests use fake models via
  `fake-ai.properties` + `FakeAiConfiguration`).
- AI: `spring.ai.model.embedding/chat` = `INVESTARY_AI_*_PROVIDER` (default `none`: the app starts, AI
  endpoints answer `503 AI_NOT_CONFIGURED`); settings under `investary.knowledge.*`.

## Security posture

- Single-user and local only. There is no authentication, so the backend must not be reachable from
  untrusted networks. It binds to loopback (`server.address`, default `127.0.0.1`, env `INVESTARY_SERVER_ADDRESS`)
  so it is not on the local network by default; Docker publishes PostgreSQL on `127.0.0.1` only. Every `/api/**`
  response carries `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` and anti-framing headers
  (`SecurityHeadersFilter`), except the email HTML preview, which frames itself. Actuator exposes only `/health`
  (no discovery index, no details).
- **Files:** uploaded files are stored under server-generated names outside the source tree. Storage
  keys are validated against strict patterns, must resolve inside the root, and are never exposed.
- **Email HTML** is untrusted: it is sanitized server-side, served with a strict CSP, rendered only in a
  sandboxed frame, and remote images are dropped.
- **External URLs** are untrusted: https only, allowlisted domains, per-hop redirect checks, DNS-level
  SSRF and rebinding protection, size and time limits, and content validation. Downloads only happen
  when the user asks for them.
- **Gmail credentials** never reach the browser or the logs: OAuth with PKCE and a browser-bound one-time
  state, `gmail.readonly` only, refresh token AES-GCM encrypted with a key from the environment, access tokens
  in memory. The integration endpoints accept only loopback clients with a loopback `Host` (DNS rebinding) and,
  for writes, no foreign `Origin`. Synced mail is untrusted like any imported EML.
- **Source text sent to an LLM** is untrusted: instructions live only in the system message, sources are
  delimited and neutralised, and citations/figures are validated against stored chunks. Logs contain ids
  and counts, never document text, prompts or API keys. With a remote provider, retrieved excerpts leave
  the machine; the default (Ollama) keeps them local.
