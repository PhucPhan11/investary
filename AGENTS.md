# AGENTS.md — Investary

Operating guide for coding agents (Claude Code, Copilot, Codex, …). Read this first; details live in
`README.md` and `docs/architecture.md`.

## What this is

A personal, local, single-user investment research assistant. It has three parts:
- **Phase 1:** a PDF research library.
- **Phase 2:** brokerage email (`.eml`) ingestion, link classification, secure background download of
  linked reports, and deterministic research items.
- **Phase 3:** a research knowledge base (PDF/email text extraction, chunks, pgvector embeddings,
  hybrid search) and a RAG assistant with backend-validated citations (`docs/phase-3-implementation.md`).
- **Phase 4:** investor profile and goals, transaction-based portfolios with manual prices, research
  matching, impact assessments and a portfolio-aware assistant (`docs/phase-4-implementation.md`).
- **Phase 5 / Milestone 1:** read-only Gmail connection (OAuth + PKCE, encrypted refresh token), brokerage
  source rules, and initial/incremental Gmail sync into the Phase 2 import (`docs/phase-5-milestone-1.md`).
- **Phase 5 / Milestone 2:** research workflows: per email/library document, approved automatic PDF downloads,
  indexing, deterministic portfolio matching and capped impact assessments, on a persistent job queue
  (`docs/phase-5-milestone-2.md`).
- **Phase 5 / Milestone 3:** daily investment brief: scheduled (cron + IANA zone) and manual generation on a
  `brief_jobs` queue, deterministic source selection, validated citations, immutable revisions
  (`docs/phase-5-milestone-3.md`).
- **Phase 5 / Milestone 4:** Automation Center (overview and health, source rules, job history and safe retry,
  runtime settings, AI usage and limits) and deterministic in-app notifications (`docs/phase-5-milestone-4.md`).
- **Phase 6 / Milestone 1:** investment decision journal: decisions with a DRAFT → DECIDED → EXECUTED / CANCELLED
  lifecycle, an immutable portfolio/investor snapshot at finalization, evidence copies, links to existing portfolio
  transactions and append-only revisions (`docs/phase-6-milestone-1.md`).
- **Phase 6 / Milestone 2:** research notebooks: a fixed set of documents and emails, chat over only those sources with
  history (context only), and cited notes (summary, consensus, timeline, FAQ) on a note queue (`docs/phase-6-milestone-2.md`).
- **Phase 6 / Milestone 3:** personal notes: the user's markdown notes (daily, tickers, themes) copied into the notes
  folder, synced into `vault_notes` and indexed as knowledge source `NOTE`, labelled as the user's notes
  (`docs/phase-6-milestone-3.md`).
- **Planned:** see "Next phases" in `README.md`. Do not add new infrastructure unless asked.

- Backend: Spring Boot 4.1, Java 21, Maven wrapper, PostgreSQL 17 + Flyway, in `backend/`.
- Frontend: Angular 22 (standalone, signals, zoneless, Vitest, SCSS, no UI library), in `frontend/`. UI in Vietnamese
  (default) and English via build-time Angular i18n (the @angular/localize package, ADR 0014).
- Infra: `infrastructure/docker-compose.yml` (PostgreSQL 17 + pgvector), config from `infrastructure/.env`.
- AI: Spring AI 2.0 model interfaces only (`EmbeddingModel`, `ChatModel`); provider by config, default
  `none` (local default: Ollama). No vector-store starter; the schema is ours (`V3`).

## Module boundaries (enforced by `ArchitectureTest`)

```
knowledge ──▶ email ──▶ research ──▶ document ──▶ common
knowledge ──▶ vault ──▶ common
intelligence ──▶ knowledge, portfolio, investor, research (Keywords only)
portfolio ──▶ common          investor ──▶ common
automation ──▶ email, research, knowledge, intelligence, document (application services only)
journal ──▶ portfolio, investor (*QueryService only), document, email, research, knowledge, intelligence
notebook ──▶ knowledge, research, document, email
```

| Module | Owns |
|---|---|
| `com.investary.document` | PDF library |
| `com.investary.email` | EML import, parsing, sanitizing, original files |
| `com.investary.research` | Links, classification, downloads/jobs, research items, `message_documents` provenance, brokerage cash / stock allocation (`research.allocation`), per-ticker stock recommendations view |
| `com.investary.knowledge` | Extraction, chunking, embeddings, `knowledge_sources` jobs, hybrid search, RAG assistant, citations |
| `com.investary.investor` | Investor profile and goals |
| `com.investary.portfolio` | Instruments, prices, portfolios, transactions; holdings/valuation/allocation computed on read |
| `com.investary.intelligence` | Research matching, analysis, impact assessments, portfolio-aware assistant, daily briefs (queue, scheduler, generation) |
| `com.investary.automation` | Gmail OAuth connection, encrypted tokens, source rules, Gmail sync (runs, cursor, message mapping), local-only filter; research workflows, stages, matches and the automation job queue; Automation Center APIs and in-app notifications |
| `com.investary.journal` | Investment decisions, lifecycle, snapshots, evidence, transaction links, revisions |
| `com.investary.notebook` | Research notebooks, their sources, chat messages, generated notes (and their jobs), citation copies |
| `com.investary.vault` | Personal markdown notes: notes folder sync, parsing into dated plain-text sections, read API |
| `com.investary.common` | Errors (`ApiException`), `LocalFileStore`, `AfterCommit`, `UrlCodec`, `PageResponse`, CORS, runtime settings (`RuntimeSettings`) |

- `common` imports no feature module. `document` imports neither `email` nor `research`. `research`
  never imports `email`.
- Cross-module calls go to `application` services, never to another module's `persistence`, `storage` or `api`.
- `intelligence` and `journal` may only use `*QueryService` classes from `portfolio` and `investor`: AI output and
  journal entries must never change portfolio, transaction or profile data. Nothing imports `journal` or `notebook`.
- `vault` depends only on `common`; only `knowledge` imports it (application services and `parsing` records). It reports
  changed notes with `NotesChangedEvent` after commit.
- `document` reacts to nothing; it publishes `DocumentDeletedEvent`, which `research` listens to.
- Nothing imports `automation`; it imports Gmail mail only through `EmailImportService.importRaw` (no second parser).
  Other modules notify it only through events published after commit (`EmailImportedEvent`,
  `DocumentUploadedEvent`, `ReportDownloadedEvent`).
- Inside a module, use the layers `api / application / domain / persistence / storage` (`email` also has `parsing`;
  `automation` also has `google` for the Google HTTP clients and `security` for token encryption and OAuth state).

## Sources of truth

- Original files are authoritative: PDFs in `investary.storage.root`, EMLs in
  `investary.email.storage.root` (`yyyy/MM/<uuid>.eml`). Database content columns, links and research
  items are **derived**.
- In development all local data lives in the git-ignored `data/` folder (`documents`, `emails`, `notes`, `tmp`, `backups`);
  the database stays in the Docker volume. Never commit, quote or graphify anything under `data/` (ADR 0015).
- Personal notes come from the "invest" folder of the user's **second-brain** repository
  (https://github.com/PhucPhan11/second-brain/tree/main/invest). That folder is the original; `data/notes` is a copy and
  `vault_notes` is derived. Correct a note there, never in `data/notes` (the next import overwrites it). Only its daily,
  tickers and themes folders are imported. An issue titled "Knowledge update from second-brain (…)" means there are new
  notes to import.
- Never put storage keys or file paths in API responses or error messages.
- Research data copies values from the source and never invents them. A source rating such as
  "Chờ mua" is the brokerage's statement, not Investary advice.

## Code map (graphify)

`graphify-out/` is a committed knowledge graph of this repository: AST nodes for code, plus concepts
extracted from docs and templates, grouped into labelled communities. Use it to find your way around, then
read the code.

| File | Use |
|---|---|
| `graphify-out/GRAPH_REPORT.md` | Start here: community list, god nodes (most-connected abstractions), surprising cross-module links, suggested questions |
| `graphify-out/graph.json` | Nodes and edges with `source_file`, `source_location`, `community_name` and a confidence (EXTRACTED / INFERRED / AMBIGUOUS) |
| `graphify-out/graph.html` | Interactive view for humans (aggregated by community) |

- **When:** architecture or navigation questions ("what uses X", "how does A reach B", "which module owns Y"),
  impact checks before a cross-module change, and onboarding to an unfamiliar module.
- **How** (the `graphify` CLI, Python package `graphifyy`; in Claude Code, the `/graphify` skill):
  - `graphify query "how does the journal build a snapshot"` searches breadth-first; `--dfs` traces one
    path; `--budget 2000` raises the token cap when the output says it was truncated.
  - `graphify path "A" "B"` gives the shortest path between two nodes; `graphify explain "X"` lists a node's
    neighbours.
  - Doc concepts can share a name with a class. If a name is ambiguous, use `<path>::Symbol` or the node id
    that the CLI prints.
  - Without the CLI, read the report, or search `graph.json` for a label and follow its edges.
- **Rules:**
  - The graph is **derived and can be stale** (its build date is the first line of the report). Open the
    cited file before you edit or claim anything. Code, this file and `ArchitectureTest` win over the graph.
  - INFERRED and AMBIGUOUS edges are hints, not facts. Never cite them as a dependency or as a rule.
  - The corpus is the repository only. Never point graphify at library PDFs, EML storage or `infrastructure/.env`.
- **Refresh:**
  - Code refreshes automatically in Claude Code: the Stop hook in `.claude/settings.json` runs
    `scripts/refresh-code-map.mjs`, which starts `graphify update .` in the background when HEAD, the uncommitted diff
    or the untracked files under `backend/src`, `frontend/src` or `scripts` changed since its last run (log:
    `.graphify_hook.log` in `graphify-out/`). Commit the refreshed map with the code.
  - By hand: `node scripts/refresh-code-map.mjs --wait` (or `graphify update .`), code only, no model.
  - Doc concepts need a model: after doc or phase changes run `/graphify . --update` in Claude Code. There, hand it
    to the `graphify-updater` subagent (`.claude/agents/graphify-updater.md`, Haiku) to keep the main model's
    tokens for planning.
  - New communities get hub names; `graphify label . --missing-only` names them with a model (optional).
  - `node scripts/check-harness.mjs` warns (never fails) when `graph.json` is older than the code.
  - Commit only the report, `graph.json`, `graph.html` and `.graphify_labels.json`. The cache, manifest,
    cost log and the interpreter and root paths are machine-local and git-ignored.

## Commands

Windows note: the default `JAVA_HOME` on this machine is JDK 17. Set JDK 21 first:
`export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.10.7-hotspot"` (bash), or the
`$env:JAVA_HOME` equivalent in PowerShell.

| Purpose | Command (from repo root unless noted) |
|---|---|
| Start Postgres | `docker compose -f infrastructure/docker-compose.yml up -d --wait` |
| Backend run (dev profile) | `cd backend && ./mvnw spring-boot:run` |
| Backend tests | `cd backend && ./mvnw verify`  (JaCoCo coverage report in `backend/target/site/jacoco/index.html`) |
| Frontend run | `cd frontend && npm start` (Vietnamese, 4200); `npm run start:en` (English, 4201) |
| Frontend i18n extract | `cd frontend && npm run extract-i18n` (then add targets to `frontend/src/locale/messages.vi.xlf`) |
| Frontend tests | `cd frontend && npm test -- --watch=false` |
| Frontend coverage | `cd frontend && npm run test:coverage` (report in `frontend/coverage/`) |
| Frontend build | `cd frontend && npm run build` |
| Harness checks | `node scripts/check-harness.mjs` |
| Refresh the code map (code only) | `node scripts/refresh-code-map.mjs --wait` |
| Back up data (DB + PDFs + EMLs + notes) | `node scripts/backup-data.mjs` (archive in the git-ignored `data/backups`, never committed) |
| Copy personal notes into data/notes | `node scripts/import-notes.mjs <vault-folder> --yes` (then **Sync notes** in the UI) |
| Restore data on another device | `node scripts/restore-data.mjs <archive> --yes` (backend stopped; replaces DB and files) |
| Remove Git Bash crash dumps (`*.stackdump`) | `node scripts/clean-stackdumps.mjs` (`--dry-run` to list; also run by the Stop hook) |

- Always use `./mvnw`, never `mvn`. The installed Maven mirrors to an unreachable corporate Nexus.
- Do not use `npx`; NVM blocks it here. Use `npm run …` or `node node_modules/.bin/…`.
- Testcontainers tests are **skipped, not failed**, without Docker. Read the surefire summary
  (`Skipped: 0`) before claiming the integration tests passed.
- IntelliJ run configurations are in `.run/`.
- CI (`.github/workflows/ci.yml`) runs the backend, frontend and harness checks on every push, on a clean Linux checkout,
  and fails if a backend test is skipped. If you change a build, test or check command, change it there too.

## Rules for changes

- **Database:**
  - Never edit an existing Flyway migration. Add `backend/src/main/resources/db/migration/V<n>__name.sql`,
    then run `node scripts/check-harness.mjs --update-migrations` to record its checksum.
  - Keep `spring.jpa.hibernate.ddl-auto=validate`; schema changes go only through Flyway.
- **Errors:** expected failures extend `ApiException` (status + `ErrorCode`), so `GlobalExceptionHandler`
  maps them without importing feature code.
- **Untrusted input:**
  - Every URL from an email is untrusted. Fetch only through `ReportDownloader`, which applies
    `UrlPolicy` and `RestrictedAddressDnsResolver`.
  - Never add a generic "fetch this URL" endpoint, and never relax the download defaults outside tests.
  - Email HTML is untrusted. Serve it only through `HtmlSanitizer`. The UI shows it in a sandboxed
    iframe, never via `innerHTML` or `bypassSecurityTrustHtml`.
- **Deletes:** deleting an email must never delete library PDFs (retention policy in `README.md`).
- **AI / knowledge base:**
  - Text from documents and emails is untrusted. Instructions go only in the system message
    (`PromptBuilder`); source text stays inside `<source>` elements.
  - Citations are built from stored chunks; never trust ids, titles, pages or figures from model output.
    Keep `CitationValidator` able only to lower the evidence status.
  - Never log document text, prompts, answers or API keys; log ids and counts.
  - A change to chunking or extraction output must bump `IndexVersion.PIPELINE`; never mix vectors of
    different models or dimensions.
  - Tests must not call a real AI provider: use `FakeAiConfiguration` + `classpath:fake-ai.properties`.
  - Never present a brokerage rating as Investary's recommendation.
  - Never machine-translate research content. The UI may show a translation only when the source published it
    (`structuredData.translations`), labelled as such (ADR 0014).
- **Portfolios:**
  - Holdings are computed from transactions by `HoldingCalculator` (weighted-average cost, BigDecimal
    `DECIMAL128`, chronological replay). Never store derived holdings; round only for display (`Money`).
  - Every transaction change must replay the full history under the portfolio lock and reject oversells.
  - Never show or compute market value or unrealized P&L without a real price observation; label
    cost-basis and market-value allocation separately.
  - Never present a portfolio-intelligence category as a trading signal or recommendation.
- **Gmail / credentials:**
  - Never return, log or store in plain text OAuth tokens, client secrets or `INVESTARY_GMAIL_TOKEN_KEY`; tokens stay
    in the backend (`TokenCipher`, `GmailAccessTokens`). Request only `gmail.readonly`.
  - Keep `/api/v1/integrations/**` and `/api/v1/automation/**` behind `LocalOnlyRequestFilter`.
  - Match source rules on the verified `From` addr-spec, never the display name. The Gmail cursor may only
    advance after the messages before it are recorded in `gmail_messages`.
  - Tests use WireMock for Google (`GmailSyncIntegrationTest`); never a real Google account or token.
- **Research workflows:**
  - Orchestrate only: call the owning modules' services, never re-implement parsing, downloading, indexing or
    matching. Downloads go only through `DownloadRequestService` (and so `UrlPolicy` / `ReportDownloader`).
  - Download automatically only for Gmail mail whose enabled rule has `auto_pdf_download`; never for uploads.
  - Stage handlers run with no transaction open; job writes keep the `claim_token` guard. Every job has a unique
    idempotency key; handlers must be safe to run again.
  - Match deterministically before any model call; never infer ETF constituents. Automatic assessments are
    unique per (portfolio, trigger source, snapshot, content) and capped per day.
  - Error summaries go through `FailureClassifier.safe` (no URLs, stack traces or secrets).
  - Tests drive workers synchronously with `WorkflowTestSupport.runAll()`; workers are off in tests.
- **Daily briefs:**
  - Reporting periods come from `investary.brief.schedule` (cron + zone); never use the JVM default zone.
  - "New" means `knowledge_sources.first_indexed_at` in the period. Keep publication, email sent, import and index
    dates apart, and never call old research received today "newly published".
  - Scheduled jobs are inserted once per scope, period and config version; brief rows are immutable revisions,
    written only in the token-guarded completion transaction. Never update a brief's content in place.
  - Figures, dates, quotes and relevance are computed in Java; model text goes through `BriefValidator`
    (allowed labels per item, no trading instructions). Identical inputs (fingerprint) must not call the model.
- **Automation Center / notifications:**
  - Runtime-editable settings go through `RuntimeSettings` with a `SettingsContributor` in the owning module; read
    them through that module's effective-settings class, never from `app_settings` directly. Validate every field
    on the backend; never put credentials in a settings section.
  - Notifications are decided by `NotificationRules` from stored, validated facts only (no model call, no email
    wording). Every notification has a stable `dedup_key`; retries and re-runs must not create a second one.
    Triggers run after commit and must never fail the work that triggered them.
  - Keep `/api/v1/notifications` and `/api/v1/briefs/jobs` behind `LocalOnlyRequestFilter`. Usage figures are
    provider-reported counts only; never estimate tokens or show costs without a configured pricing source.
- **Decision journal:**
  - Transactions are the financial source of truth. The journal never creates, edits or infers trades; execution is an
    explicit user action (BUY/SELL/REBALANCE need a linked transaction). Intended quantity/allocation/price are notes.
  - The snapshot is built only from `PortfolioQueryService` / `InvestorQueryService` results, written once at finalize and
    never updated; record missing prices, never estimate a value.
  - Every write checks `expectedVersion` and appends a `decision_revisions` row; revisions, snapshots, evidence and links
    are never updated in content or deleted (soft removal with a reason). After finalization only narrative fields change.
  - Evidence copies title, date, location and excerpt; a deleted source shows unavailable (FK `ON DELETE SET NULL`) and
    is never replaced by another source.
- **Research notebooks:**
  - Retrieval and note evidence use only the notebook's sources (`SearchFilters.scopedTo`); an empty scope never calls
    the model. A filter is resolved to concrete sources once, when added.
  - Chat history is context only: `<previous_turn>` elements with citation markers removed, never cited.
  - Note text is validated per item against the labels it may cite; uncited items and trading instructions
    (`TradingLanguage`) are dropped into limitations. Dates, publishers and ratings come from stored records.
  - Notes run on `notebook_notes` with the claim-token guard; identical inputs (fingerprint) reuse the DONE note.
    A DONE note is never changed; citations are copies (`ON DELETE SET NULL`).
- **Personal notes:**
  - A `NOTE` source is the user's own derived text, never brokerage material: no publisher, cited as "Your note", and the
    prompt says "Theo ghi chú của bạn". Never present a rating quoted in a note as Investary's or the brokerage's
    current view without the original source.
  - Notes never feed daily briefs (`ResearchAvailabilityService.available`), research workflows, research matching,
    impact assessments or the portfolio assistant (`SearchFilters.withoutNotes()`).
  - Read notes only from the configured notes folder (inside the root, `.md` only, size cap); never from a path in a
    request. A missing folder must never delete rows. Never return the folder or file paths.
  - Render note text as plain text only (`<pre>`), never as HTML. Keep `/api/v1/notes` behind `LocalOnlyRequestFilter`.
  - `data/notes` is personal data: never commit, quote or graphify it. Test fixtures are synthetic (`backend/src/test/resources/notes`).
- **Brokerage allocation:**
  - Allocation figures are copied from the report page by `AllocationReportParser` (no model). A split that is not
    printed consistently (labels vs headline, sums not 100%) stores nothing; never infer or round a range.
  - Chart weeks are used only when every label has exactly one range and the last label is the report date; they are
    always labelled `CHART`, and a week's own report wins.
  - Show allocations as the brokerage's opinion, never Investary advice. Keep `/api/v1/allocations/rescan` local-only.
- **Brokerage recommendations page:** read-only over `STOCK_RECOMMENDATION` items; show the rating exactly as the source
  wrote it (never map it to a category or signal), translations only when the source published them.
- **Config:** new settings go to `application.yml` with an env override, and are documented in the
  `README.md` configuration table.
- **Test data:**
  - Never commit real emails, PDFs, data backups or `infrastructure/.env`. The repository is public; user data moves
    between devices only as a backup archive outside git (ADR 0015).
  - Fixtures are synthetic and live in `backend/src/test/resources/eml/`; research PDFs are generated in
    tests (`TestResearchPdfs`), never committed. The evaluation set is `backend/src/test/resources/knowledge/eval/questions.json`.
  - Tests must not contact real websites; use WireMock.
- **Git:** do not commit, push or create branches unless the user asks. Work happens on per-phase branches.

## Before you finish

1. Run the relevant tests: `./mvnw verify` and/or `npm test -- --watch=false` plus `npm run build`.
2. Run `node scripts/check-harness.mjs`.
3. If you changed behaviour, commands or config, update `README.md` and `docs/architecture.md`.
   Record architecture decisions in `docs/adr/`.
4. If something went wrong that could happen again, add a note in `docs/failures/`. It must include
   `## Prevention` and `## Detection` sections; the check script enforces this.
5. Report exactly which commands ran and their results; never claim tests passed if they were skipped.

## Known pitfalls (details in `docs/failures/`)

- Maven mirror, JDK 17 and `npx` blocked → `docs/failures/0001-toolchain-maven-jdk-npx.md`
- Spring Boot 4 / Jackson 3 / Testcontainers 2 package moves → `docs/failures/0002-spring-boot-4-package-moves.md`
- Module dependency cycles → `docs/failures/0003-module-dependency-cycle.md`
- Background worker in integration tests → `docs/failures/0004-integration-test-background-worker.md`
- Real personal emails → `docs/failures/0005-real-email-data.md`
- Claude browser pane blocks iframes → `docs/failures/0006-embedded-browser-iframe.md`
- Java text-block SQL losing trailing spaces → `docs/failures/0007-text-block-sql-trailing-space.md`
- IntelliJ run configs: terminal before-launch task, lost Maven wrapper → `docs/failures/0008-intellij-run-config-terminal-before-launch.md`
- Business dates vs JVM time zone → `docs/failures/0009-market-date-vs-jvm-zone.md`
- The `.gitignore` storage rule hid the Java `storage` packages → `docs/failures/0010-gitignore-storage-hides-java-packages.md`
- Shell heredocs dropping Java regex escapes → `docs/failures/0011-shell-heredoc-drops-java-escapes.md`
- Angular specs that mutate plain objects do not re-render → `docs/failures/0012-angular-spec-plain-object-mutation.md`
- Translated `ng-container` messages losing the space between them → `docs/failures/0013-angular-i18n-lost-space.md`
- Git Bash crash dumps (`bash.exe.stackdump`) failing the harness → `docs/failures/0014-git-bash-stackdump.md`
- Per-row lookups in list views (N+1) and search waiting on a down embedding model → `docs/failures/0015-n-plus-one-job-history.md`
- Checks that only pass on the development machine (file modes, build output) → `docs/failures/0016-checks-that-only-pass-locally.md`
