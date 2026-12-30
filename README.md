# Investary

[![CI](https://github.com/PhucPhan11/investary/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/PhucPhan11/investary/actions/workflows/ci.yml)

Personal, AI-ready investment research assistant.

- **Phase 1:** a modular-monolith Spring Boot backend, an Angular frontend and PostgreSQL, with
  **research PDF management** (upload, list, view metadata, download, delete).
- **Phase 2:** **email research ingestion**. Import brokerage emails (`.eml`), keep the originals,
  extract readable content and links, classify research links, download selected reports securely in
  the background into the document library, and extract a few research items deterministically.
- **Phase 3:** **research knowledge base and assistant**. PDFs and emails are indexed (page-aware text
  extraction, chunking, embeddings in PostgreSQL + pgvector), searched with hybrid retrieval, and
  questions are answered in Vietnamese by a configurable LLM (default: local Ollama) with
  backend-validated citations. See [docs/phase-3-implementation.md](docs/phase-3-implementation.md).
- **Phase 4:** **portfolio-aware investment intelligence**. An investor profile and goals, portfolios
  built from transactions (weighted-average cost, manual price observations, honest valuation status),
  research matched to holdings, saved impact assessments that go stale when holdings or evidence change,
  and a portfolio-aware assistant mode. The AI only reads portfolio data. See
  [docs/phase-4-implementation.md](docs/phase-4-implementation.md).
- **Phase 5 / Milestone 1:** **Gmail integration**. Connect one Gmail account read-only (OAuth 2.0 + PKCE,
  encrypted refresh token, never sent to the browser), define the brokerage senders to import, and let an
  initial lookback plus incremental history sync (scheduled or *Sync now*) feed matching messages into the
  Phase 2 import as their original bytes. See [docs/phase-5-milestone-1.md](docs/phase-5-milestone-1.md).
- **Phase 5 / Milestone 2:** **automated research processing**. Each new email (Gmail or upload) or library
  document runs a persistent workflow: approved PDF links are downloaded (Gmail rules with automatic download
  only), the email and its reports are indexed, research is matched to holdings by ticker, and an impact
  assessment is created for matched portfolios (daily cap). Failed steps can be retried without re-importing.
  See [docs/phase-5-milestone-2.md](docs/phase-5-milestone-2.md).
- **Phase 5 / Milestone 3:** **daily investment brief**. Every morning (08:00 Asia/Ho_Chi_Minh by default) a
  Vietnamese brief per portfolio lists the research that became searchable in the period, what it means for
  each holding, research to read next, differing brokerage views, follow-ups and limitations. Facts, quotes
  and dates come from stored records; the optional model part is validated against the cited chunks.
  See [docs/phase-5-milestone-3.md](docs/phase-5-milestone-3.md).
- **Phase 5 / Milestone 4:** **Automation Center and in-app notifications**. One place (`/automation`) for the
  Gmail connection and sync history, record counts and component health, brokerage source rules, job history
  with attempt history and safe retry, runtime settings (Gmail polling, processing, brief schedule, AI limits)
  and AI usage. A header bell shows deterministic, de-duplicated notifications (portfolio research, risks,
  conflicting views, brief ready, sync and processing failures).
  See [docs/phase-5-milestone-4.md](docs/phase-5-milestone-4.md).
- **Phase 6 / Milestone 1:** **investment decision journal**. Record BUY, SELL, HOLD, REBALANCE and OBSERVE
  decisions with their rationale, expected outcome, assumptions, risks and invalidation conditions; finalizing
  stores an immutable portfolio and investor snapshot; attach evidence (PDFs, emails, research items, stored
  citations, impact assessments) as copies that stay visible when a source is deleted; link the real portfolio
  transactions that executed the decision. Every change is an append-only revision; concurrent edits conflict.
  See [docs/phase-6-milestone-1.md](docs/phase-6-milestone-1.md).
- **Phase 6 / Milestone 2:** **research notebooks** (NotebookLM-style). Pick a set of reports and emails, chat
  with only those sources (follow-up questions keep the conversation as context), and generate cited notes: a
  briefing summary, consensus and disagreement per ticker, a timeline of views and suggested questions.
  See [docs/phase-6-milestone-2.md](docs/phase-6-milestone-2.md).
- **Phase 6 / Milestone 3:** **personal notes**. Copy your own markdown notes (daily market notes, one file per
  ticker, one per theme) into `data/notes`, sync them, and the research assistant and notebooks can search and cite
  them, always labelled as your notes, never as brokerage research. Each dated entry keeps its own date.
  See [docs/phase-6-milestone-3.md](docs/phase-6-milestone-3.md).

> ⚠️ **Local, single-user only.** There is **no authentication or authorization**. The backend binds to
> loopback (`127.0.0.1`) by default, so it is reachable only from this machine; credential and personal
> endpoints add a further local-only check. Never expose the backend (port 8080) or the database to a network
> you do not fully control — set `INVESTARY_SERVER_ADDRESS=0.0.0.0` only if you understand there is no auth.

---

## Architecture overview

```
investary/
├── backend/          Spring Boot 4.1 · Java 21 · Maven (wrapper included)
│   └── src/main/java/com/investary/
│       ├── document/     PDF library: api, application, domain, persistence, storage
│       ├── email/        EML import: api, application, domain, persistence, parsing, storage
│       ├── research/     Links, classification, secure downloads/jobs, research items, provenance
│       ├── knowledge/    Extraction, chunking, embeddings, index jobs, hybrid search, RAG assistant
│       ├── investor/     Investor profile and goals
│       ├── portfolio/    Instruments, prices, portfolios, transactions, holdings/valuation/allocation
│       ├── intelligence/ Research matching, impact assessments, portfolio-aware assistant (read-only)
│       ├── automation/   Gmail OAuth, source rules, Gmail sync (Phase 5 / M1); research workflows and jobs (M2)
│       ├── journal/      Investment decision journal: decisions, snapshots, evidence, transaction links, revisions
│       └── common/       Errors (RFC 9457), file store, tx helpers, CORS, shared web types
├── frontend/         Angular 22 · standalone components · signals · SCSS (no UI library)
├── infrastructure/   docker-compose.yml (PostgreSQL 17 + pgvector), .env.example
└── docs/             architecture.md, phase-2/3/4-implementation.md, ADRs
```

- **Modular monolith.** One deployable backend, organised by business capability. Dependencies point one way:
  `knowledge → email → research → document → common`; `investor` and `portfolio` depend only on `common`,
  and `intelligence` sits on top of `knowledge`, `portfolio` and `investor`; `automation` imports Gmail mail
  through `email`'s import service; `journal` reads the other modules and is imported by none. See [docs/architecture.md](docs/architecture.md).
- **Sources of truth.** Original files are authoritative: PDFs in the document store, `.eml` files in
  the email store, both in the git-ignored `data/` folder in development (never committed). PostgreSQL holds metadata and *derived* data (parsed text,
  links, research items), which can be regenerated from the originals.
- **Schema.** Flyway owns it (`backend/src/main/resources/db/migration`); Hibernate only validates.

## Prerequisites

| Tool | Version used | Notes |
|------|--------------|-------|
| JDK | 21 | `JAVA_HOME` **must** point at a JDK 21. The build fails fast otherwise |
| Docker + Compose | Docker 29 / Compose v2+ | For PostgreSQL and the Testcontainers tests |
| Node.js / npm | Node 22.22+, 24.15+ or 26 · npm 11 | Required by Angular 22 |
| Ollama (optional) | any recent | Only for the research assistant: `ollama pull bge-m3` and `ollama pull qwen3:8b` |

Maven itself is **not** required: use the bundled wrapper (`./mvnw` / `mvnw.cmd`). It downloads
Maven 3.9.11 from Maven Central, which also avoids a global `settings.xml` that mirrors to an
unreachable corporate repository.

## Local development

### 1. Start PostgreSQL

```bash
cp infrastructure/.env.example infrastructure/.env   # then set a real POSTGRES_PASSWORD
docker compose -f infrastructure/docker-compose.yml up -d --wait
```

The database listens on `127.0.0.1:5432` only. Data persists in the `investary_postgres-data` volume.

### 2. Start the backend (http://localhost:8080)

```bash
cd backend
./mvnw spring-boot:run
```

PowerShell, if your default `JAVA_HOME` is not JDK 21:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot'; cd backend; .\mvnw.cmd spring-boot:run
```

`spring-boot:run` activates the **`dev`** profile, which:
- reads `POSTGRES_*` from `infrastructure/.env`
- allows CORS from `http://localhost:4200` and `http://localhost:4201`
- logs in plain text

Flyway migrates the schema on startup. An existing Phase 1 database is upgraded in place (V1 → V2).

### 3. Start the frontend (http://localhost:4200)

```bash
cd frontend
npm install
npm start            # Vietnamese UI on http://localhost:4200 (default)
npm run start:en     # English UI on http://localhost:4201 (optional, in a second terminal)
```

The Angular dev server proxies `/api` to `http://localhost:8080` (`frontend/proxy.conf.json`).

#### Languages (Vietnamese / English)

The UI is translated at build time with `@angular/localize` (ADR 0014). English is the source language in
the code; Vietnamese comes from `frontend/src/locale/messages.vi.xlf` and is the default.

- `ng serve` serves one language at a time, so development runs two servers: Vietnamese on 4200 and English
  on 4201. The **VI | EN** switch in the header opens the same page on the other server (it reloads the page).
- `npm run build` builds both languages: `dist/investary-frontend/browser/vi/` and `.../en/`, each with its own
  base href (`/vi/`, `/en/`). There the switch links between `/vi/…` and `/en/…`.
- Dates and numbers follow the language (`20/11/2026`, `1.234,5` in Vietnamese).
- Only the interface is translated. Research content (email text, PDFs, research items, AI answers, briefs,
  backend messages) stays in its source language. When a brokerage email carries the same research in several
  languages (TCBS: Vietnamese and English), the email page shows the items in the UI language and offers
  "Show all languages"; a translation published by the source (for example `structuredData.translations.en`) is
  shown labelled "Source-provided translation". Investary never machine-translates research.
- Adding UI text: give it a custom id (`i18n="@@area.key"` in templates, `` $localize`:@@area.key:Text` `` in
  TypeScript), run `npm run extract-i18n`, and add the Vietnamese `<target>` to `messages.vi.xlf`. The `vi` build
  fails on a missing translation.

### Running from IntelliJ IDEA

Shared run configurations live in `.run/` and appear in the Run/Debug list when you open the repository
root. They work in IntelliJ IDEA Community, because they use only Maven, Shell Script, Remote JVM
Debug and Compound configurations.

| Configuration | What it does |
|---------------|--------------|
| **Investary (all) - dev up** | Starts *Backend (dev)* (and Postgres before it) and *Frontend (npm start)* together |
| **Investary (all) - dev down** | `infrastructure/stop-dev.ps1`: stops the backend (java on 8080), the frontend (node on 4200 and 4201) and Postgres (`docker compose stop`; data is kept) |
| Postgres (docker compose) | `infrastructure/start-postgres.ps1` → `docker compose -f infrastructure/docker-compose.yml up -d --wait` (runs automatically before the backend) |
| Backend (dev) | `spring-boot:run` with the `dev` profile, through the Maven wrapper |
| Backend (debug) | Same as above, with the debug agent listening on `localhost:5005` |
| Attach backend debugger (5005) | Remote JVM Debug; start it after *Backend (debug)* is up |
| Frontend (npm start) | Angular dev server on http://localhost:4200 (Vietnamese) |
| Frontend EN (npm run start:en) | Angular dev server on http://localhost:4201 (English) |
| Backend tests (verify) | `mvnw verify` (needs Docker for the Testcontainers tests) |
| Frontend tests | `npm test -- --watch=false` |
| Harness check | `node scripts/check-harness.mjs` (see "Working with AI coding agents") |

To move your data to another device, see "Back up and move your data" below.

One-time setup:
1. *File → Project Structure → Project → SDK*: select a JDK 21 (any vendor/name). The Maven
   configurations use the project SDK, so they do not depend on what the JDK is called.
2. Create `infrastructure/.env` as described in step 1 below.
3. Run `npm install` in `frontend/` once.

If IntelliJ cannot resolve something, open the configuration and re-select it:
- the JDK (*Runner → JRE*)
- the Maven home (*Use Maven wrapper*)
- for Shell Script configurations, the shell interpreter (PowerShell on Windows)

*Postgres (docker compose)* must not run "in terminal": as a before-launch task IntelliJ has to wait for
its process to exit (`docs/failures/0008-intellij-run-config-terminal-before-launch.md`).

### 4. Use it

- **Document library:** upload PDFs with optional brokerage, report type, ticker and publication date.
- **Email research:**
  1. Export a brokerage email from your mail client as `.eml` (Gmail: ⋮ → *Download message*;
     Outlook: *Save as*) and import it.
  2. The detail page shows the email text, a safe HTML preview, research links with categories, and
     extracted research items.
  3. Click **Download** on a research link. The PDF appears under *Linked reports* and in the document
     library, and the document page shows which emails it came from.

## Configuration

Backend settings live in `backend/src/main/resources/application.yml` (production-safe defaults) and
`application-dev.yml` (local overrides). Override them with environment variables:

| Variable | Default | Purpose |
|----------|---------|---------|
| `INVESTARY_SERVER_ADDRESS` | `127.0.0.1` | Network interface the backend listens on; loopback only by default (there is no auth). Set `0.0.0.0` to reach it from another device |
| `INVESTARY_DB_URL` | `jdbc:postgresql://localhost:5432/investary` | JDBC URL |
| `INVESTARY_DB_USERNAME` | `investary` | DB user |
| `INVESTARY_DB_PASSWORD` | — (dev profile falls back to `POSTGRES_PASSWORD` from `.env`) | DB password |
| `INVESTARY_STORAGE_ROOT` | dev: `data/documents` in the project; otherwise `~/.investary/documents` | Original PDFs |
| `INVESTARY_EMAIL_STORAGE_ROOT` | dev: `data/emails`; otherwise `~/.investary/emails` | Original EML files |
| `INVESTARY_NOTES_ROOT` | dev: `data/notes`; otherwise `~/.investary/notes` | Personal markdown notes (`daily/`, `tickers/`, `themes/`), copied in by `scripts/import-notes.mjs` |
| `INVESTARY_NOTES_MAX_FILE_SIZE` | `2MB` | Larger note files are skipped by a sync |
| `INVESTARY_MAX_UPLOAD_SIZE` / `INVESTARY_MAX_REQUEST_SIZE` | `50MB` / `52MB` | Multipart limits (larger → 413) |
| `INVESTARY_EMAIL_MAX_SIZE` | `25MB` | Largest accepted `.eml` |
| `INVESTARY_RECOMMENDATIONS_WINDOW_DAYS` | `30` | A stock counts as currently recommended when its newest brokerage recommendation is at most this many days old (`/recommendations`; 1–365) |
| `INVESTARY_DOWNLOAD_EXTRA_DOMAINS` | — | Extra domains allowed for report downloads (comma-separated) |
| `INVESTARY_DOWNLOAD_MAX_SIZE` | `50MB` | Largest downloaded report |
| `INVESTARY_DOWNLOAD_TEMP_DIR` | dev: `data/tmp`; otherwise `~/.investary/tmp` | Partial downloads before validation |
| `INVESTARY_DOWNLOAD_WORKER_ENABLED` | `true` | Run the background download worker |
| `INVESTARY_CORS_ALLOWED_ORIGINS` | none (dev: `http://localhost:4200,http://localhost:4201`) | Comma-separated browser origins |
| `INVESTARY_LOG_FORMAT` | `ecs` (dev: plain text) | Structured console logging format |
| `INVESTARY_AI_EMBEDDING_PROVIDER` / `INVESTARY_AI_CHAT_PROVIDER` | `none` | `ollama` to enable the knowledge base / assistant |
| `INVESTARY_OLLAMA_BASE_URL` | `http://localhost:11434` | Ollama endpoint |
| `INVESTARY_EMBEDDING_MODEL` / `INVESTARY_EMBEDDING_DIMENSIONS` | `bge-m3` / `1024` | Embedding model and its vector size (part of the index version) |
| `INVESTARY_CHAT_MODEL` | `qwen3:8b` | Chat model for answers |
| `INVESTARY_AI_TIMEOUT` | `120s` | Provider request / answer timeout |
| `INVESTARY_OLLAMA_KEEP_ALIVE` | `30m` | How long Ollama keeps the chat and embedding models loaded after a request (Ollama's default is 5m; a reload costs seconds) |
| `INVESTARY_AI_DOWN_BACKOFF` | `30s` | After an embedding failure, searches skip the query embedding (keyword-only, `mode: LEXICAL_ONLY`) for this long instead of waiting on the provider |
| `INVESTARY_KNOWLEDGE_AUTO_INDEX` | `true` | Track new and existing documents/emails for indexing |
| `INVESTARY_KNOWLEDGE_WORKER_ENABLED` | `true` | Run the background indexing worker |
| `INVESTARY_PRICE_STALE_AFTER_DAYS` | `7` | A manual price older than this marks the holding's valuation stale |
| `INVESTARY_RESEARCH_FRESH_DAYS` | `90` | Matched research older than this (by publication date) is flagged outdated |
| `INVESTARY_CONCENTRATION_THRESHOLD_PCT` | `30` | Cost-basis weight above which the analysis reports a concentration (reference only) |
| `INVESTARY_GMAIL_CLIENT_ID` / `INVESTARY_GMAIL_CLIENT_SECRET` | — | Google OAuth client (*Web application*); Gmail stays "not configured" without them |
| `INVESTARY_GMAIL_TOKEN_KEY` | — | Base64 32-byte AES key that encrypts the stored refresh token (changing it forces a reconnect) |
| `INVESTARY_GMAIL_REDIRECT_URI` | `http://localhost:8080/api/v1/integrations/gmail/callback` | Must equal the redirect URI registered for the client |
| `INVESTARY_GMAIL_UI_REDIRECT_URL` | `http://localhost:4200/automation` | Where the OAuth callback sends the browser |
| `INVESTARY_GMAIL_SYNC_SCHEDULER_ENABLED` / `INVESTARY_GMAIL_SYNC_INTERVAL` | `true` / `30m` | Periodic Gmail sync |
| `INVESTARY_GMAIL_INITIAL_LOOKBACK_DAYS` | `30` | Window of the first sync |
| `INVESTARY_GMAIL_MAX_MESSAGES_PER_RUN` | `200` | Matching messages handled per run; the rest continue next run |
| `INVESTARY_GMAIL_RECOVERY_MAX_LOOKBACK_DAYS` | `30` | Upper bound of the re-check window when Gmail's history cursor expired |
| `INVESTARY_WORKFLOW_ENABLED` | `true` | Start research workflows automatically for new sources (manual processing always works) |
| `INVESTARY_WORKFLOW_WORKER_ENABLED` / `INVESTARY_WORKFLOW_CONCURRENCY` | `true` / `2` | Background workflow worker and its thread count |
| `INVESTARY_WORKFLOW_MAX_ATTEMPTS` / `INVESTARY_WORKFLOW_RETRY_BACKOFF` | `3` / `1m` | Attempts per workflow job; first retry delay (doubles, with jitter) |
| `INVESTARY_WORKFLOW_MAX_DOWNLOADS_PER_EMAIL` / `INVESTARY_WORKFLOW_MAX_DOWNLOADS_PER_SYNC_RUN` | `5` / `20` | Automatic PDF downloads per email and per Gmail sync run |
| `INVESTARY_WORKFLOW_AUTO_ASSESS` / `INVESTARY_WORKFLOW_MAX_AUTO_ASSESSMENTS_PER_DAY` | `true` / `20` | Automatic impact assessments for matched portfolios, and their daily cap |
| `INVESTARY_WORKFLOW_ASSESS_MARKET_CONTEXT` | `false` | Also assess market-wide commentary for every portfolio |
| `INVESTARY_AI_MAX_CONCURRENT_CHAT` / `INVESTARY_AI_MAX_CONCURRENT_EMBEDDING` | `2` / `1` | Process-wide limits on concurrent model calls |
| `INVESTARY_BRIEF_ENABLED` | `true` | Scheduled daily briefs and manual generation |
| `INVESTARY_BRIEF_CRON` / `INVESTARY_BRIEF_ZONE` | `0 0 8 * * *` / `Asia/Ho_Chi_Minh` | When briefs run (Spring cron, seconds first) and the IANA zone of the reporting periods |
| `INVESTARY_BRIEF_CATCH_UP_WINDOW` | `12h` | After downtime, a missed run is still generated when it is at most this old |
| `INVESTARY_BRIEF_NO_RESEARCH_MODE` | `MINIMAL` | `MINIMAL`: a short "no material new research" brief; `SKIP`: only a SKIPPED record |
| `INVESTARY_BRIEF_WORKER_ENABLED` | `true` | Brief scheduler and generation worker in this process |
| `INVESTARY_BRIEF_MAX_AI_PER_DAY` | `10` | Briefs per day whose AI part is generated; later ones are deterministic only |
| `INVESTARY_NOTEBOOK_MAX_SOURCES` | `200` | Documents and emails one notebook may hold |
| `INVESTARY_NOTEBOOK_CHAT_HISTORY_TURNS` | `6` | Earlier question/answer pairs sent with a notebook question (context only) |
| `INVESTARY_NOTEBOOK_NOTE_SOURCES` | `20` | Sources read for one generated note; the rest are listed as omitted |
| `INVESTARY_NOTEBOOK_DAILY_NOTE_LIMIT` | `30` | Notebook notes per day that may call the model (reused notes do not count) |
| `INVESTARY_NOTEBOOK_WORKER_ENABLED` | `true` | Notebook note worker in this process |
| `INVESTARY_GMAIL_SYNC_TICK` | `1m` | How often the scheduler checks whether the polling interval has passed |
| `INVESTARY_WORKFLOW_MAX_MANUAL_RETRIES` | `5` | Manual retries per automation job |
| `INVESTARY_WORKFLOW_STUCK_JOB_AFTER` | `1h` | A queued job not updated for this long marks the component health as degraded |

**Runtime settings (Milestone 4).** The values above are the defaults. The Automation Center's *Settings* tab can
override the Gmail polling switch, interval, initial window and per-run limit; automatic PDF download (global
switch), download caps, attempts, retry backoff, automatic assessment and worker concurrency (applies after a
restart); the brief switch, time, zone, default portfolio and no-research behaviour; and the AI limits
(daily analyses, daily AI briefs, concurrent chat/embedding requests, daily token budget of automatic calls).
Overrides are stored in `app_settings` and win until reset. Worker on/off switches and credentials stay
configuration-only (ADR 0012).

**Brokerages** are configured under `investary.research.brokerages` (defaults: TCBS `tcbs.com.vn`,
SSI `ssi.com.vn`, VNDIRECT `vndirect.com.vn`, VCBS `vcbs.com.vn`, MBS `mbs.com.vn`). Their domains are used to:
- identify the brokerage from the sender's address
- build the **download allowlist** (sub-domains included)

MBS emails link to a web page, not to the PDF itself, so their reports are not downloaded: upload the PDF by hand.

Download timeouts, redirects, retries and worker settings are under `investary.download.*`. Gmail endpoint
URLs, timeouts, retries, the sync lock lease and the OAuth state TTL are under `investary.gmail.*`. Workflow
wait intervals and timeouts, the lease and the reconcile interval are under `investary.workflow.*`. Brief source
and context limits, attempts, the model timeout and the worker are under `investary.brief.*`. Notebook chat and
note limits, attempts, backoff and the note worker are under `investary.notebook.*`.

Secrets live only in `infrastructure/.env` or environment variables. `.env`, `storage/`, `*.pdf` and
`*.eml` are git-ignored; only the synthetic test fixtures under `backend/src/test/resources/eml/` are
tracked.

## Email ingestion (Phase 2)

### Import workflow

1. **Validate:** `.eml` extension or `message/rfc822`, size ≤ `INVESTARY_EMAIL_MAX_SIZE`.
2. **Duplicates:** the SHA-256 of the raw file identifies a duplicate. A re-import returns `409` with
   `existingEmailId`. `Message-ID` is stored and indexed but is **not** treated as unique. A different
   file with the same Message-ID is imported, and the detail view lists it under `sameMessageIdAs`.
3. **Parse** with Angus Mail (Jakarta Mail), leniently:
   - RFC 2047 headers, any charset, multipart trees, attachments.
   - Input without email headers is rejected (`400 INVALID_EMAIL`).
   - Problems in single parts mark the email `PARTIAL` but keep it.
4. **Store** the original as `<email-root>/yyyy/MM/<uuid>.eml`. The original filename is never used in a path.
5. **Persist**, in one transaction: metadata, attachment metadata, classified links and research items.
   If that fails, the stored file is removed.
6. **After commit:** PDF attachments go into the document library (`ATTACHMENT` relationship).

### Parsing and content

- HTML is the primary body; plain text is used when there is no HTML.
- The body is walked in reading order as *blocks*:
  - Headings are `h1–h6` or short, fully bold paragraphs; `1. …` marks a top-level heading.
  - Each block records its section path, its leading bold label (`VN-Index:`), and its language
    (Vietnamese vs English, by diacritics).
- **Normalized text** keeps every figure as written and drops invisible preheader filler.
- **HTML is untrusted.** The preview endpoint serves a jsoup-sanitized copy:
  - no scripts, event handlers, styles, forms or embedded content
  - images replaced by their alt text, so no tracking pixels load
  - links unwrapped
  - served with a strict `Content-Security-Policy`
  The UI shows it in a sandboxed iframe without scripts; readable text is the default view.

### Links and classification

- Every `http(s)` link is stored **exactly as found** (`originalUrl`). Known click trackers are unwrapped
  into `targetUrl`; today that is Amazon SES `…awstrack.me/L0/<encoded target>/…`, as used by TCBS.
  Downloads use the target, so the tracker is never contacted. `#anchors`, `mailto:`, `javascript:`
  and similar links are ignored.
- Links are deduplicated per email by target URL.
- **Rule-based classifier.** Rules run in order, first match wins, and the rule name is stored with the link:

  | Category | Typical evidence | Initial status |
  |----------|------------------|----------------|
  | `NAVIGATION` | unsubscribe/subscribe, social sites, login/app links, "view all reports" listings | `SKIPPED` |
  | `PROMOTION` | promotion sections (`ưu đãi`, `khuyến mãi`), `/uu-dai/` paths, promo wording | `SKIPPED` |
  | `STOCK_RESEARCH` | PDF + ticker in link text or file name (`IMP - …`, `/oneclick/VIC.pdf`) | `READY` |
  | `MARKET_REPORT` | PDF + market/bond/macro wording | `READY` |
  | `RESEARCH_REPORT` | any other PDF, or report wording on a non-PDF link | `READY` / `DISCOVERED` |
  | `OTHER` | nothing confident | `DISCOVERED` |

  Statuses: `DISCOVERED`, `READY`, `DOWNLOADING`, `DOWNLOADED`, `FAILED`, `SKIPPED`. A URL ending in
  `.pdf` is only a hint; the downloaded bytes must be a PDF.

### Secure report downloads

Nothing is downloaded automatically. A user picks a link, and
`POST /api/v1/emails/{id}/links/{linkId}/download` queues a job (`202 Accepted`, `Location` = link status).

- **URL policy, applied to the request and to every redirect hop (max 5, followed manually):**
  - **https only** (`allow-http=false`)
  - host on the **allowlist** (brokerage domains + `INVESTARY_DOWNLOAD_EXTRA_DOMAINS`)
  - no credentials in the URL
  - standard ports only
- **Address check (SSRF / DNS rebinding):**
  - The HTTP client's DNS resolver rejects any host that resolves to loopback, private (RFC 1918),
    carrier-grade NAT, link-local (incl. `169.254.169.254`), multicast, reserved, IPv6 unique-local,
    or IPv4-mapped/NAT64 forms of those.
  - The client connects to exactly the addresses it checked, on every connection.
- **Limits:** no proxy, cookies or automatic retries in the client; connect/read timeouts; an overall
  deadline; a size cap by `Content-Length` and while streaming.
- **Validation:** the body is streamed to a temp file and accepted only if it carries a `%PDF-`
  signature. HTML login pages and expired links are rejected. Temp files are always deleted.
- **Storage:** the PDF goes through the Phase 1 `DocumentService` (same checks and storage). Identical
  content links to the **existing** document instead of storing a copy.

### Background jobs, errors and retry

- `download_jobs` is a database-backed queue: one job per link.
- **Worker:** a poller (every 2 s) claims jobs with `FOR UPDATE SKIP LOCKED` and a fresh claim token.
  It runs them on a bounded pool (`concurrency=2`) and only claims as many jobs as it has free threads.
- **Leases:** a job still `RUNNING` after its lease (5 min), for example after a crash or restart, is
  re-queued, or failed if it used all its attempts. A worker whose claim expired cannot overwrite the result.
- **Failures:**
  - Transient (timeouts, 5xx, 429) retry automatically with exponential backoff (`max-attempts=3`).
  - Permanent ones fail at once: expired/404/410, not a PDF, too large, blocked by policy.
  - The error is stored on the link and shown in the UI.
- **Retry and idempotency:** retrying is the same `POST …/download` on a `FAILED` link. Requesting a
  link that is already downloading returns `202`; one already downloaded returns `200`.

### Research items (deterministic)

- Sections are recognised by bilingual heading keywords:
  - *Thị trường chung / General market* → `MARKET_UPDATE`
  - *Vĩ mô / Macro* → `MACRO_UPDATE`
  - *Ngành / Sectors* → `INDUSTRY_UPDATE`
  - *Tin doanh nghiệp / Corporate news* → `COMPANY_NEWS` (ticker from the `MWG:` label)
  - *Khuyến nghị / Recommendation* → `STOCK_RECOMMENDATION`
- A recommendation is only recorded when the source states one explicitly as `TICKER - <rating> - …`
  with a known rating phrase. The rating is kept **verbatim** (e.g. "Chờ mua"); this is the
  brokerage's statement, **not** an Investary recommendation.
- Vietnamese and English copies of one recommendation are merged into one item.
- Every item keeps the original paragraph, its language, `source_location` (block + section path) and
  `extraction_method = RULES_V1`. No figures are parsed, computed or inferred. Promotions and footers
  are ignored.

### Retention policy for deletes

- **Deleting an email** removes the email, its links, research items, attachment metadata, download
  jobs and document associations, and deletes its original `.eml`. **PDFs in the document library are
  never deleted with an email**, because other emails may reference them.
- **Deleting a document** removes its associations; links that pointed at it become `READY` again.

## Gmail sync (Phase 5 / Milestone 1)

1. **Google Cloud (once):** create a project, enable the Gmail API, configure the consent screen (External,
   *Testing*, yourself as test user, scope `gmail.readonly`) and create a **Web application** OAuth client
   with the redirect URI `http://localhost:8080/api/v1/integrations/gmail/callback`. Step by step:
   [docs/phase-5-milestone-1.md](docs/phase-5-milestone-1.md#google-cloud-setup-manual-once).
2. Put `INVESTARY_GMAIL_CLIENT_ID`, `INVESTARY_GMAIL_CLIENT_SECRET` and `INVESTARY_GMAIL_TOKEN_KEY`
   (generate it with `node -e "console.log(require('crypto').randomBytes(32).toString('base64'))"`) into
   `infrastructure/.env` and restart the backend.
3. Open **http://localhost:4200/automation** (use `localhost`, not `127.0.0.1`). Add a source per brokerage
   (e.g. TCBS → `tcbs.com.vn`, SSI → `ssi.com.vn`, VNDIRECT → `vndirect.com.vn`, VCBS → `vcbs.com.vn`,
   MBS → `mbs.com.vn`; these are examples, not built in), then **Connect Gmail** and **Sync now**.

- Only messages whose `From` address (never the display name) matches an enabled source are imported, through
  the Phase 2 import (same parser, original bytes, SHA-256 duplicates). Messages Gmail marks `dmarc=fail` are
  rejected. Mail that matches no source is never stored.
- The first sync looks back 30 days; later syncs read Gmail's history every 30 minutes. If Gmail's history
  expired, a bounded window since the last success is re-checked.
- Tokens stay in the backend (refresh token AES-GCM encrypted). The Gmail endpoints answer only requests from
  this computer (`403 LOCAL_ONLY` otherwise). In Google's *Testing* mode the authorization expires after 7
  days; the page then asks you to reconnect.

## Automated research processing (Phase 5 / Milestone 2)

- Every new email (Gmail sync or EML upload) and every PDF uploaded to the library gets a **workflow**:
  import → links → reports → knowledge base → holdings → impact. Its stages are shown on the email and
  document pages ("Automated processing"), with *Process now / again* and *Retry failed steps*.
- **Automatic PDF downloads** happen only for Gmail messages whose source rule has *automatic PDF download*
  on, only for links classified as research PDFs, through the same secure downloader as the manual button,
  and at most 5 per email / 20 per sync run. Uploaded EML files keep the manual Download button; a manual
  download continues the workflow (indexing, matching, assessment).
- Matching is deterministic (tickers already in the research vs. symbols/aliases of open holdings; ETF
  constituents are never guessed). Only matched portfolios get an assessment, at most 20 new ones per day,
  never twice for the same holdings and content.
- Emails and documents imported **before** this version are processed only when you click *Process now*.
- Failures are retried with backoff when transient; permanent ones are shown with a short reason and can be
  retried manually. Details: [docs/phase-5-milestone-2.md](docs/phase-5-milestone-2.md).

## Daily investment brief (Phase 5 / Milestone 3)

- Open **Daily brief** (`/briefs`). A brief covers the period from the previous scheduled run to this one
  (08:00 → 08:00 Asia/Ho_Chi_Minh by default) and contains: summary, market overview (research only, no prices),
  updates per holding, research opportunities (reading priorities, not buy signals), risks and differing
  brokerage views, suggested follow-ups (never trading instructions), and sources with their limitations.
- **What counts as new:** a source that first became searchable in the period. An email received today with an
  old report is labelled "received in this period, published on …", never "new". Reports still being indexed
  are listed as pending; a source indexed after the period belongs to the next brief.
- Items are labelled *Investary data*, *From source* (quoted, cited) or *AI interpretation* (validated against
  its citations). Without a model, or when the model fails, the brief is still written without the AI part
  (status *Partial*).
- *Generate now* (portfolio, date) and *Regenerate* run on a job queue; a regeneration with unchanged inputs
  reuses the latest revision without calling the model, otherwise it adds a revision (older ones are kept).
  Details: [docs/phase-5-milestone-3.md](docs/phase-5-milestone-3.md).
- The list shows the latest generation jobs (failed ones can be retried); the detail shows the reporting period,
  zone, generation time, source freshness and evidence limitations (Milestone 4).

## Automation Center and notifications (Phase 5 / Milestone 4)

- Open **Automation** (`/automation`): *Overview* (Gmail connection, last success and failure, next sync, sync
  history, record counts for 24 h / 7 days / 30 days, component health), *Sources* (rules with broad-rule warnings;
  a public mailbox domain such as `gmail.com` must be confirmed; automatic PDF download asks before it is switched
  on), *Jobs* (filters, attempt history, retry checked by the backend), *Settings* and *AI usage* (requests,
  failures and provider-reported tokens; no cost is computed).
- The bell in the header shows unread notifications. They are created by deterministic rules from stored
  matches, validated assessments, explicit brokerage rating conflicts and job states, once per fact
  (deduplication key). There is no e-mail, Telegram or mobile delivery.
- Details: [docs/phase-5-milestone-4.md](docs/phase-5-milestone-4.md), [ADR 0012](docs/adr/0012-runtime-settings-and-notifications.md).

## Decision journal (Phase 6 / Milestone 1)

1. **Journal → New decision:** type (BUY, SELL, HOLD, REBALANCE, OBSERVE), portfolio (or none for a watchlist
   decision), instrument, date, title, rationale, expected outcome, horizon, assumptions, risks, invalidation
   conditions, review date and optional intended quantity / allocation / price (notes only, never orders).
2. Drafts stay editable. **Finalize** stores the snapshot: holdings, quantity, cost basis, weights, prices that
   exist (missing ones are listed, never estimated), the valuation date, and your risk profile and goals.
3. **Attach evidence** (supporting, contradicting, background): a library PDF, an imported email, a research item,
   a stored citation (chunk id) or an impact assessment. Title, date, location and excerpt are copied; a deleted
   source shows as *Source unavailable* with those copies.
4. **Link transaction** connects existing portfolio transactions (several per decision). **Mark executed** needs at
   least one linked transaction for BUY, SELL and REBALANCE; HOLD and OBSERVE need none. **Cancel** needs a reason.
5. After finalization, **Amend** changes only the narrative fields and needs a reason; type, portfolio, instrument,
   date and intended figures stay fixed. The **History** lists every revision with its diff.

- The journal never creates, edits or infers trades and never changes holdings or valuations.
- Details: [docs/phase-6-milestone-1.md](docs/phase-6-milestone-1.md), [ADR 0013](docs/adr/0013-decision-journal.md).

## Research notebooks (Phase 6 / Milestone 2)

1. **Notebooks → Create notebook**, then **Add sources**: tick library reports or emails, or add every indexed
   source matching a ticker, brokerage, type or date range (resolved once; later research is not added).
2. **Chat** answers only from those sources and cites them; follow-up questions see the earlier turns as context.
3. **Notes** generates a briefing summary, consensus and disagreement for a ticker, a timeline of views for a
   ticker, or suggested questions. Ratings shown are the brokerages' statements copied from their emails.
   Unchanged inputs return the earlier note without calling the model.

- Sources that are not indexed are listed but not used; use **Index** on the source.
- Details: [docs/phase-6-milestone-2.md](docs/phase-6-milestone-2.md), [ADR 0016](docs/adr/0016-research-notebooks.md).

## Personal notes (Phase 6 / Milestone 3)

Your own markdown notes, for example ones you keep in an Obsidian-style vault and build from brokerage newsletters:

```
<notes folder>/daily/YYYY/MM/YYYY-MM-DD.md   one note per trading day, split on "##" sections
<notes folder>/tickers/<TICKER>.md           one append-only file per ticker, one "###" entry per date
<notes folder>/themes/<kebab-case>.md        one append-only file per sector or macro theme
```

**Source:** the notes in this project come from the
[second-brain](https://github.com/PhucPhan11/second-brain) repository, folder
[`invest/`](https://github.com/PhucPhan11/second-brain/tree/main/invest). Only its `daily/`, `tickers/` and `themes/`
folders are imported; `outlook/`, `reports/` and `data/` are not. Edit notes there, not in the copy. To refresh, pull
second-brain, then follow steps 1 and 2 with its `invest` folder.

1. Copy them into the notes folder (default `data/notes`, git-ignored). The script mirrors the three folders and shows
   what would change; `--yes` copies. Other files (`reports/index.md`, `data/*.csv`, hidden folders) are not copied.

   ```bash
   node scripts/import-notes.mjs C:/path/to/vault/invest          # dry run
   node scripts/import-notes.mjs C:/path/to/vault/invest --yes
   ```
2. **Notes → Sync notes** reads the folder: new notes are added, changed ones updated, deleted ones removed (with
   their index). A missing folder removes nothing. Then the notes are indexed like PDFs and emails.
3. Ask the research assistant (filter **Your notes**, or all sources), or add notes to a notebook (**Your notes** tab).

- Notes are cited with a **Your note** tag and the date of the entry; the assistant writes "Theo ghi chú của bạn".
  They are the user's own derived text, not brokerage material: a question naming a brokerage ("TCBS nói gì…")
  searches that brokerage's reports and emails only.
- Notes are left out of daily briefs, portfolio research matching, impact assessments and the portfolio assistant.
- Wikilinks become plain text and empty "Quyết định của mình" placeholders are dropped; filled ones stay.
- Details: [docs/phase-6-milestone-3.md](docs/phase-6-milestone-3.md), [ADR 0017](docs/adr/0017-personal-notes-source.md).

## Brokerage cash / stock allocation (TCBS)

**TCBS allocation** (`/allocation`) shows how much TCBS recommends holding in stocks and in cash, read from its weekly
"Báo cáo khuyến nghị phân bổ Tiền mặt — Cổ phiếu" reports in the library. The Dashboard shows the latest split.

- Every new PDF is checked (upload, email attachment or downloaded report). The report is recognised by its page title,
  and the split, stance, summary and VN-Index line are copied from page 1 without a model. A split that does not add up
  to 100% stores nothing.
- The history lists one row per week. A week with its own report in the library shows that report (**Weekly report**).
  A missing week is read from the 8-week chart printed in a later report (**From the chart in the report of dd/MM**).
  A chart that cannot be read reliably is left out.
- **Scan library again** checks reports that were in the library before this feature.
- The figures are TCBS's opinion, never Investary's advice. Details: [ADR 0018](docs/adr/0018-brokerage-allocation-reports.md).

## Brokerage stock recommendations (TCBS)

**TCBS recommendations** (`/recommendations`) lists the newest rating TCBS gave each stock in its newsletters
(for example `SAB - Chờ mua - …`), with TCBS's own text, the date, a link to the email and to TCBS's PDFs about the
ticker in the library.

- The data are the `STOCK_RECOMMENDATION` research items already extracted from the emails; nothing new is parsed and no
  model is called. Ratings are shown exactly as written.
- A stock is **current** when its newest recommendation is at most `INVESTARY_RECOMMENDATIONS_WINDOW_DAYS` (30) days old;
  older ones are behind **Show older recommendations**. Earlier ratings of a stock can be expanded.
- A translation is shown only when TCBS published it in the same email, labelled as such.
- The ratings are TCBS's opinion, never Investary's advice. Details: [ADR 0019](docs/adr/0019-brokerage-stock-recommendations-page.md).

## Research assistant (Phase 3)

1. Install [Ollama](https://ollama.com) and pull the models: `ollama pull bge-m3` and `ollama pull qwen3:8b`.
2. In `infrastructure/.env` set `INVESTARY_AI_EMBEDDING_PROVIDER=ollama` and `INVESTARY_AI_CHAT_PROVIDER=ollama`
   (see `.env.example`), then restart the backend.
3. Existing and new PDFs and emails are indexed in the background. Each document and email page shows
   its index status with **Index now / Retry / Reindex**. Scanned PDFs show "OCR required".
4. Open **Research assistant**, ask in Vietnamese, optionally filter by brokerage, ticker, source type or
   dates. Click `S1`, `S2`… to see the cited passage and open the source.

- Without a provider the app works as before; the assistant page explains what is missing and the
  AI endpoints answer `503 AI_NOT_CONFIGURED`.
- **Changing the embedding model** (or chunk settings) makes existing chunks *stale*: they are no longer
  searched until you reindex them (see below). Unchanged text with the same model is never re-embedded.
- Answers are grounded in your stored documents only; brokerage ratings are third-party opinions, the
  data may be outdated, and nothing here is investment advice.

```bash
curl -X POST -H "Content-Type: application/json" -d '{"scope":"STALE"}' http://localhost:8080/api/v1/knowledge/reindex
```

## Portfolios and portfolio intelligence (Phase 4)

1. **Profile** (optional): risk tolerance, horizon, preferred instrument types, restrictions, goals.
2. **Portfolios → New portfolio**, then add transactions. Use **Opening position** for holdings bought
   before you started tracking (quantity and cost per unit). Create instruments inline; add other names
   (e.g. "Vinamilk") so research mentioning the company by name is matched.
3. **Add price** on a holding to record a price or NAV you read somewhere, with its source and date.
   Without prices only cost-basis figures are shown; market value and unrealized P&L appear only when
   every holding is priced, and prices older than 7 days are flagged.
4. **Research insights** on the portfolio page: *Find relevant research* (direct research, passing
   mentions, market context) and *Run impact assessment* (deterministic; with an AI model also a
   validated, cited interpretation). Saved assessments show **Stale** after holdings or evidence change.
5. **Research assistant → Portfolio-aware:** choose the portfolio; the answer separates portfolio data,
   cited research and the assistant's remarks.

- Transactions are replayed in date order on every change; an edit or delete that would make a sell
  exceed the holding on its date is rejected and nothing changes.
- Weighted-average cost includes fees and taxes. Corporate actions (splits, bonus shares, dividends)
  are not modelled: enter adjustments manually. One currency per portfolio, no FX.
- Nothing here is investment advice or a trading signal; the AI cannot change your data.

### Upgrading an existing database to Phase 3

The Compose file now uses `pgvector/pgvector:0.8.7-pg17` (Debian) instead of `postgres:17.6-alpine`. The
data volume is reused. Because text collation can differ between Alpine and Debian, back up first and
rebuild indexes once after switching:

```bash
docker exec investary-postgres pg_dump -U investary -d investary -Fc > investary-backup.dump
```

```bash
docker compose -f infrastructure/docker-compose.yml up -d --wait
```

```bash
docker exec investary-postgres psql -U investary -d investary -c "REINDEX DATABASE investary;"
```

Flyway applies `V3` on the next backend start.

## Back up and move your data

Your data is the PostgreSQL database (Docker volume `investary_postgres-data`) plus the project's `data/` folder:

```
data/            git-ignored; never commit it
  documents/     library PDFs        (INVESTARY_STORAGE_ROOT, dev default ../data/documents from backend/)
  emails/        original emails     (INVESTARY_EMAIL_STORAGE_ROOT)
  notes/         personal notes      (INVESTARY_NOTES_ROOT, scripts/import-notes.mjs)
  tmp/           partial downloads   (INVESTARY_DOWNLOAD_TEMP_DIR)
  backups/       backup archives     (scripts/backup-data.mjs)
```

It is **not** in git and must never be: this repository is public, emails contain personal data and brokerage reports
are third-party content (ADR 0015). `.gitignore`, `.graphifyignore` and the harness check keep `data/` out. Move it
to another device as a backup archive instead.

On the device that has the data (PostgreSQL running; stop the backend for a fully consistent copy):

```bash
node scripts/backup-data.mjs                 # → data/backups/investary-backup-<date>-<time>.tar.gz
node scripts/backup-data.mjs --out D:/Backup # or a folder outside the repository
```

Copy the archive privately (OneDrive, Google Drive, USB). On the other device, after `git pull` and creating
`infrastructure/.env`:

```bash
docker compose -f infrastructure/docker-compose.yml up -d --wait
node scripts/restore-data.mjs <archive>        # shows what would be replaced; changes nothing
node scripts/restore-data.mjs <archive> --yes  # restores
```

- The restore **replaces** the database and the documents, emails and notes folders (an archive made before notes
  existed keeps the current notes folder). The backend must be stopped. The current data is saved
  first as `investary-pre-restore-*.tar.gz` (in `data/backups`, or `--safety-out <folder>`).
- The archive holds `database.dump` (`pg_dump` custom format), `documents/`, `emails/`, `notes/` and `manifest.json`
  (counts, schema version, dump SHA-256). The checksum is verified and the restored counts are compared with it.
- Restore into code that is the same or newer: Flyway migrates the restored database forward on the next start.
- A connected Gmail account only works on a device with the same `INVESTARY_GMAIL_TOKEN_KEY`; otherwise reconnect it.
- Two devices do not merge: the last restore wins. Back up on the device you worked on, restore on the other.
- Options for unusual setups: `--container`, `--db-user`, `--db-name`; the scripts need Docker and `tar`
  (built into Windows 10+, macOS and Linux).

## Database migrations

Migrations are in `backend/src/main/resources/db/migration` as `V<n>__<description>.sql`. Flyway runs
them on startup. Never edit an applied migration; add a new one.

| Version | Tables |
|---------|--------|
| `V1` | `document` (unique storage key and SHA-256, checks, indexes) |
| `V2` | `source_messages`, `source_attachments`, `source_links`, `message_documents`, `research_items`, `download_jobs` |
| `V3` | `vector` extension, `knowledge_sources`, `knowledge_chunks` |
| `V4` | `investor_profile`, `investor_goals`, `instruments`, `portfolios`, `portfolio_transactions`, `instrument_prices` |
| `V5` | `impact_assessments`, `impact_assessment_items` |
| `V6` | `gmail_accounts`, `email_source_rules`, `gmail_sync_runs`, `gmail_messages`; `source_messages.source_type` allows `GMAIL` |
| `V7` | `workflow_settings`, `research_workflows`, `workflow_stages`, `automation_jobs`, `workflow_portfolio_matches`; trigger and version columns on `impact_assessments` |
| `V8` | `brief_jobs`, `briefs`, `brief_sources`; `knowledge_sources.first_indexed_at` |
| `V9` | `app_settings`, `notifications`, `automation_job_attempts`, `ai_usage_daily`; `briefs.ai_status` allows `SKIPPED_LIMIT` |
| `V11` | `notebooks`, `notebook_sources`, `notebook_messages`, `notebook_notes`, `notebook_citations`; `NOTEBOOK_NOTE` AI usage purpose |
| `V10` | `investment_decisions`, `decision_portfolio_snapshots`, `decision_evidence`, `decision_transaction_links`, `decision_revisions`; trigger keeping revisions and snapshots append-only |
| `V12` | `vault_notes`; `vault_note_id` on `knowledge_sources`, `notebook_sources`, `notebook_citations`; source type `NOTE`, date basis `NOTE_ENTRY` |
| `V13` | `allocation_recommendations`, `allocation_history_points` (brokerage cash / stock split per report, cascade on document delete) |

V2 is additive: it leaves `document` untouched and only adds foreign keys to it
(`ON DELETE SET NULL` / `CASCADE` on association rows).

## Testing

```bash
cd backend && ./mvnw verify          # unit, web-layer, WireMock and PostgreSQL (Testcontainers) tests
cd frontend && npm test -- --watch=false
cd frontend && npm run build
```

Coverage: `./mvnw verify` also writes a JaCoCo report to `backend/target/site/jacoco/` (`index.html`, `jacoco.csv`);
`npm run test:coverage` writes the Vitest (v8) report to `frontend/coverage/` (HTML, lcov, summary). Both folders are
git-ignored. Run them one after the other: the frontend coverage workers can be killed when memory is short.

**CI:** GitHub Actions (`.github/workflows/ci.yml`) runs on every push to any branch, and by hand from the Actions tab.
Three jobs run on a clean Linux machine: `backend` (`./mvnw verify`, and it fails if any test was skipped), `frontend`
(`npm ci`, tests, and the `vi` and `en` builds) and `harness` (`node scripts/check-harness.mjs`). It needs no secrets. When
the backend job fails, its test reports are attached to the run as `surefire-reports`.

| Area | Suites |
|------|--------|
| Phase 1 documents | `PdfSignatureValidatorTest`, `LocalFileSystemDocumentStorageTest`, `DocumentServiceTest`, `DocumentControllerTest`, `DocumentIntegrationTest` |
| EML parsing | `EmlParserTest` (HTML-only, plain, multipart, RFC 2047 B/Q headers, attachments, bad charset, broken MIME, non-emails), `ContentAnalyzerTest`, `HtmlSanitizerTest`, `TrackingLinkUnwrapperTest` |
| Links & research | `LinkClassifierTest`, `ResearchItemExtractorTest` |
| Download security | `UrlPolicyTest`, `RestrictedAddressDnsResolverTest` (private ranges, mapped IPv6, DNS rebinding), `ReportDownloaderTest` (WireMock: redirects, blocked hops, loops, 404/410, 503, HTML instead of PDF, size limits, timeouts, localhost blocked) |
| Persistence | `DownloadJobQueueTest` (concurrent claims, lease recovery, stale tokens, backoff), `FlywayUpgradeTest` (Phase 1 data survives V2), `LocalFileStoreTest` |
| End-to-end | `EmailIngestionIntegrationTest` (import → links → background download from WireMock → library → provenance across emails → delete rules → retries → PDF attachments → search/filter) |
| Knowledge base & RAG | `PdfTextExtractorTest`, `EmailTextExtractorTest`, `TextChunkerTest`, `TickerDetectorTest`, `EmbeddingServiceTest`, `QueryAnalysisTest`, `CitationValidatorTest`, `ResearchAssistantServiceTest`, `KnowledgeControllerTest`, `ResearchControllerTest`, `KnowledgeBaseIntegrationTest`, `KnowledgeEvaluationTest` (writes `backend/target/knowledge-eval-report.md`) |
| Gmail sync (Phase 5 / M1) | `TokenCipherTest`, `OAuthStateStoreTest` (one-time state, browser binding, PKCE vector), `SenderVerifierTest`, `RuleMatcherTest`, `GmailQueryValidatorTest`, `SourceRuleServiceTest`, `GoogleClientsTest` (WireMock: code exchange, refresh, `invalid_grant`, revoke, pagination, 401 refresh, 429/403/503 retries, history 404), `LocalOnlyRequestFilterTest`, `AutomationControllersTest`, `GmailSyncIntegrationTest` (OAuth callback, initial/incremental/recovery sync, duplicates, limits, rejects, transient failures, interrupted runs, revoked grant, disconnect) |
| Research workflows (Phase 5 / M2) | `WorkflowPoliciesTest` (status policy, failure classification, safe summaries, backoff), `AutomationJobQueueTest` (concurrent claims, idempotent enqueue, waits, lease recovery, stale tokens), `ResearchWorkflowIntegrationTest` (end to end with WireMock + fake models: auto download, manual download re-open, no links, duplicate import, failed/partial downloads, rule off, shared PDF, failed indexing + retry, failed LLM + retry, daily cap, restart recovery, deletion mid-workflow, pre-M2 sources, reconcile, library upload) |
| Automation Center (Phase 5 / M4) | `NotificationRulesTest` (eligibility, promotional text ignored, keys), `SystemHealthTest`, `RetryPolicyTest`, `SourceRuleWarningsTest`, `AiConcurrencyLimitsTest` (resize), `BriefSettingsTest`, `GmailScheduleTest`, `BriefGeneratorTest` (daily AI limit), `AutomationCenterIntegrationTest` (settings persistence/validation/conflict/reset, resized limits, daily analysis cap and token budget enforced, usage recorded and reported, overview metrics vs records and health without workers, concurrent retries, retry cap and attempt history, job filters, brief job retry, notification creation, deduplication, read/unread) |
| Decision journal (Phase 6 / M1) | `DecisionSnapshotFactoryTest` (copied figures, missing prices, watchlist, diffs), `DecisionControllerTest`, `DecisionJournalIntegrationTest` (create, draft edit, finalize, snapshot unchanged after new trades and prices, amendments and locked fields, append-only trigger, cancel, invalid transitions, HOLD/OBSERVE without transactions, evidence of every kind, missing and deleted sources, transaction link rules, changed/deleted transactions, stale and concurrent writes, list filters) |
| Research notebooks (Phase 6 / M2) | `NoteComposerTest` (per-source labels, uncited and trading items, figure checks, stored ratings, ordering), `PromptBuilderTest` (history as context, markers stripped), `NotebookControllerTest`, `NotebookIntegrationTest` (scoped chat without a model call outside the scope, history, filter resolution, version conflict, all note kinds, reuse, retries and manual retry, citation outliving a deleted source) |
| Personal notes (Phase 6 / M3) | `MarkdownNoteParserTest` (daily/ticker/theme sections, entry dates, wikilinks, decision placeholders, rejected files), `VaultSyncServiceTest` (missing folder removes nothing), `VaultIntegrationTest` (sync add/update/remove and idempotency, no paths in responses, NOTE indexing with entry dates, exclusion from portfolio research and briefs, re-indexing of changed notes, notebook over notes with `personal note` sources and citations that outlive the note) |
| Brokerage allocation | `AllocationReportParserTest` (labelled and headline splits, disagreeing or invalid splits rejected, stance and summary, VN-Index line, chart matched by position, year roll-over, unreadable charts left out), `AllocationIntegrationTest` (synthetic PDFs: extraction on upload, REPORT / CHART weeks and `chartDiffers`, idempotent re-extraction, cascade on delete, other PDFs ignored, rescan counts, local-only rescan); frontend `allocation-page.spec.ts`, `dashboard.spec.ts` |
| Brokerage recommendations | `RecommendationServiceTest` (latest per ticker, history order, window cut-off, verbatim rating and title fallback, source translations, PDFs by ticker capped), `RecommendationControllerTest` (defaults, window bounds); frontend `recommendation-page.spec.ts` |
| Frontend | API services, error mapping, file-size pipe, app shell and notification bell, email inbox (search debounce, sender filter), email detail (retry action, download polling), index status, research assistant, briefs (generation status and retry, freshness, citation navigation), Automation Center (overview states, source rule validation and broad-rule acknowledgement, settings forms, job filters and retry, job detail polling, AI usage), notifications, decision journal (list filters, create/amend form, finalize, cancel reason, snapshot, unavailable evidence, link states, history), notebooks (create, citations as buttons, ask, consensus rendering, ticker note polling, source picker incl. notes), personal notes (list, kind filter, sync result, missing folder), source tags |

- Tests that need Docker are **skipped** (not failed) without a Docker daemon; check the surefire summary.
- No test contacts a real website or a real AI provider (fake embedding and scripted chat models).
- Fixtures are synthetic: `backend/src/test/resources/eml/tcbs-style-newsletter.eml` copies the
  structure of a real TCBS newsletter with invented content.

### Trying it with your own emails

Import a real `.eml` through the UI. It stays in your local email store and is never committed.
Downloads only reach allowlisted brokerage domains over HTTPS. To allow another provider, add it to
`investary.research.brokerages` or set `INVESTARY_DOWNLOAD_EXTRA_DOMAINS`.

## Working with AI coding agents

The repository carries a small agent harness, so a new AI session starts with the project's rules
instead of rediscovering them:

- **`AGENTS.md`:** tool-neutral operating guide covering module boundaries, exact commands, rules for
  changes and the "before you finish" checklist. `CLAUDE.md` imports it, and `backend/CLAUDE.md` /
  `frontend/CLAUDE.md` add stack-specific notes.
- **`docs/failures/`:** failure memory. Real problems from earlier phases, each with Prevention and Detection.
- **`graphify-out/`:** a committed code map (knowledge graph) of the repository. Agents read
  `GRAPH_REPORT.md` or run `graphify query "<question>"` to navigate, then verify in the source. Usage, the
  staleness rules and the refresh steps are in the "Code map (graphify)" section of `AGENTS.md`. In Claude Code a
  Stop hook refreshes the code part in the background after code changes (`scripts/refresh-code-map.mjs`); the
  doc update and community labels run in the `graphify-updater` subagent on Haiku (`.claude/agents/`). The same
  hook removes Git Bash crash dumps (`*.stackdump`) with `scripts/clean-stackdumps.mjs`.
- **Checks:**
  - `ArchitectureTest` (part of `./mvnw verify`) enforces the module dependency direction.
  - `node scripts/check-harness.mjs` blocks committed real emails/PDFs/`.env`, edits to applied Flyway
    migrations, stale paths or npm scripts in the agent docs, and incomplete failure notes. It warns (without
    failing) when the graphify code map is older than the code.
  - After adding a migration, record it with `node scripts/check-harness.mjs --update-migrations`.

Details: `docs/harness/adoption-report.md`.

## API

Errors use RFC 9457 `application/problem+json` with a machine-readable `code`:
`VALIDATION_FAILED`, `INVALID_DOCUMENT`, `DOCUMENT_NOT_FOUND`, `DUPLICATE_DOCUMENT`, `INVALID_EMAIL`,
`DUPLICATE_EMAIL`, `EMAIL_NOT_FOUND`, `LINK_NOT_FOUND`, `DOWNLOAD_NOT_ALLOWED`, `PAYLOAD_TOO_LARGE`,
`STORAGE_ERROR`, `INTERNAL_ERROR`, `KNOWLEDGE_JOB_NOT_FOUND`, `AI_NOT_CONFIGURED` (503), `AI_PROVIDER_ERROR` (502),
`AI_TIMEOUT` (504), `GMAIL_NOT_CONFIGURED` (503), `GMAIL_NOT_CONNECTED` (409), `GMAIL_SYNC_IN_PROGRESS` (409),
`SYNC_RUN_NOT_FOUND`, `SOURCE_RULE_NOT_FOUND`, `DUPLICATE_SOURCE_RULE` (409), `LOCAL_ONLY` (403), `GOAL_NOT_FOUND`, `INSTRUMENT_NOT_FOUND`, `DUPLICATE_INSTRUMENT` (409), `INSTRUMENT_IN_USE` (409),
`PRICE_NOT_FOUND`, `DUPLICATE_PRICE` (409), `PORTFOLIO_NOT_FOUND`, `DUPLICATE_PORTFOLIO` (409), `TRANSACTION_NOT_FOUND`,
`INSUFFICIENT_HOLDINGS` (422), `CURRENCY_MISMATCH` (422), `PORTFOLIO_REQUIRED` (422), `ASSESSMENT_NOT_FOUND`.

### Documents

| Method | Path | Result |
|--------|------|--------|
| `POST` | `/api/v1/documents` | `201` metadata · `400` non-PDF / invalid fields · `409` duplicate (`existingDocumentId`) · `413` |
| `GET` | `/api/v1/documents?page=0&size=20&sort=uploadedAt,desc` | `200` page envelope (`size` ≤ 100) |
| `GET` | `/api/v1/documents/{id}` | `200` · `404` |
| `GET` | `/api/v1/documents/{id}/download` | `200` `application/pdf` attachment · `404` |
| `DELETE` | `/api/v1/documents/{id}` | `204` · `404` |

Upload fields: `file` (required), `brokerageCompany` (≤200), `reportType` (`MARKET_OVERVIEW`,
`MACROECONOMIC`, `INDUSTRY_ANALYSIS`, `STOCK_ANALYSIS`, `ETF_RESEARCH`, `OTHER`), `ticker`
(1–15 of `A-Z 0-9 . -`), `publishedOn` (`yyyy-MM-dd`, not in the future).

### Emails

| Method | Path | Result |
|--------|------|--------|
| `POST` | `/api/v1/emails/import` (multipart `file`) | `201` detail · `400` · `409` (`existingEmailId`) · `413` |
| `GET` | `/api/v1/emails?q=&sender=&documentId=&page=&size=` | `200` page of summaries with link/report counts |
| `GET` | `/api/v1/emails/senders` | distinct senders |
| `GET` | `/api/v1/emails/{id}` | metadata, recipients, normalized text, languages, attachments, counts |
| `GET` | `/api/v1/emails/{id}/html` | sanitized HTML preview (strict CSP) |
| `GET` | `/api/v1/emails/{id}/original` | original `.eml` (`message/rfc822`) |
| `GET` | `/api/v1/emails/{id}/links` · `/{id}/links/{linkId}` | links with category, status, rule, ticker and download job state |
| `POST` | `/api/v1/emails/{id}/links/{linkId}/download` | `202` queued/running (+`Location`) · `200` already stored · `422 DOWNLOAD_NOT_ALLOWED` |
| `GET` | `/api/v1/emails/{id}/documents` | linked library documents (`ATTACHMENT` / `LINKED_REPORT`) |
| `GET` | `/api/v1/emails/{id}/research-items` | extracted items with provenance |
| `DELETE` | `/api/v1/emails/{id}` | `204` (see retention policy) |

### Knowledge base and research assistant

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/knowledge/status` | models, index version, counts, stale/untracked sources |
| `POST` | `/api/v1/knowledge/index/documents/{id}` · `/index/emails/{id}` · `/index/notes/{id}` | `202` job (index, retry or reindex) · `404` |
| `GET` | `/api/v1/knowledge/documents/{id}` · `/emails/{id}` · `/notes/{id}` · `/jobs/{id}` | index state (`NOT_INDEXED` if untracked) |
| `POST` | `/api/v1/knowledge/reindex` with `scope` = `ALL`, `FAILED`, `STALE` or `MISSING` | `202 {queued}` (local-only) |
| `POST` | `/api/v1/research/search` | hybrid search: `{query, ticker, brokerage, sourceType, from, to, maxResults}` (`sourceType` `DOCUMENT`, `EMAIL` or `NOTE`); when the embedding model is missing or failing it answers keyword-only with `mode: LEXICAL_ONLY` instead of an error |
| `POST` | `/api/v1/research/ask` | `{question, …same filters}` → answer, `evidenceStatus`, citations, gaps, warnings |

### Investor, portfolios and intelligence (Phase 4)

| Method | Path | Result |
|--------|------|--------|
| `GET`/`PUT` | `/api/v1/investor/profile` | self-declared profile (`configured: false` until saved) |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/v1/investor/goals[/{id}]` | goals |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/v1/instruments[/{id}]` | instruments (`?q=` search) |
| `GET`/`POST`/`DELETE` | `/api/v1/instruments/{id}/prices[/{priceId}]` | manual price observations `{price, asOf, source, note}` |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/v1/portfolios[/{id}]` | portfolios |
| `GET` | `/api/v1/portfolios/{id}/summary` · `/holdings` · `/allocation` | computed from transactions and prices |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/v1/portfolios/{id}/transactions[/{transactionId}]` | `BUY`/`SELL`/`OPENING_POSITION`, revalidated by full replay |
| `POST` | `/api/v1/intelligence/portfolios/{id}/analyze` | deterministic analysis and research coverage |
| `POST` | `/api/v1/intelligence/portfolios/{id}/relevant-research` | `{brokerage, from, to}` → matched evidence |
| `POST`/`GET` | `/api/v1/intelligence/portfolios/{id}/impact-assessments` | create / list (with stale flags) |
| `GET`/`DELETE` | `/api/v1/intelligence/impact-assessments/{id}` | saved assessment |
| `POST` | `/api/v1/intelligence/ask` | `{question, portfolioId}` → facts, cited answer, warnings |

### Gmail integration and source rules (Phase 5 / M1, local-only)

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/integrations/gmail/status` | configured flag, account, running, last run, imported total, schedule (never tokens) |
| `POST` | `/api/v1/integrations/gmail/connect` | `{authorizationUrl}` + HttpOnly binding cookie · `503 GMAIL_NOT_CONFIGURED` |
| `GET` | `/api/v1/integrations/gmail/callback` | `303` to the UI with `?gmail=connected` or `?gmail=error&reason=<CODE>` |
| `POST` | `/api/v1/integrations/gmail/disconnect` | `204` (revokes at Google, deletes tokens, keeps imported emails) |
| `POST` | `/api/v1/integrations/gmail/sync` | `202 {runId}` · `409 GMAIL_SYNC_IN_PROGRESS` · `409 GMAIL_NOT_CONNECTED` |
| `GET` | `/api/v1/integrations/gmail/sync-history[/{runId}]` | page of runs (counters, mode, status, error) / one run |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/v1/automation/sources[/{id}]` | brokerage source rules `{name, senderAddresses, senderDomains, subjectKeywords, gmailQuery, enabled, autoImport, autoPdfDownload, acknowledgeBroadRule?}`; responses carry `warnings` · `422 BROAD_SOURCE_RULE` for an unconfirmed public mailbox domain |

### Research workflows and jobs (Phase 5 / M2, local-only)

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/automation/workflows/{sourceId}` | workflow of an email or document: status, stages (status, reason, counts), matches, jobs · `NOT_STARTED` view · `404 WORKFLOW_NOT_FOUND` |
| `POST` | `/api/v1/automation/workflows/{sourceId}/process` | `202` start, retry failed jobs, or run again |
| `GET` | `/api/v1/automation/jobs?status=&type=&workflowId=&from=&to=&sourceType=&ruleId=&page=&size=` | page of jobs (status, attempts, safe error summary, reported tokens, source title, `retryable`, `retryBlockedReason`) |
| `GET` | `/api/v1/automation/jobs/{id}` | job, its workflow stages, attempt history · `404 AUTOMATION_JOB_NOT_FOUND` |
| `POST` | `/api/v1/automation/jobs/{id}/retry` | `202` · `409 JOB_NOT_RETRYABLE` unless the job failed (or its source was deleted) · `409 RETRY_LIMIT_REACHED` |

### Automation Center and notifications (Phase 5 / M4, local-only)

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/automation/overview?period=24h\|7d\|30d` | Gmail status, record counts for the window, component health |
| `GET` | `/api/v1/automation/settings` | sections `gmail`, `processing`, `brief`, `ai`: value, default, bounds, overridden, read-only, applies-after-restart, version |
| `PUT` | `/api/v1/automation/settings/{section}` | body `{version, values}` · `422 INVALID_SETTINGS` with field errors · `409 SETTINGS_CONFLICT` |
| `DELETE` | `/api/v1/automation/settings/{section}/{field}` | reset to the configured default |
| `GET` | `/api/v1/automation/usage?period=day\|week&days=` | AI requests, failures, provider-reported tokens, brief generations, analyses, limits and today's use |
| `GET` | `/api/v1/briefs/jobs?status=&from=&to=&page=&size=` | brief generation jobs, newest first |
| `POST` | `/api/v1/briefs/jobs/{id}/retry` | `202` · `409 JOB_NOT_RETRYABLE` unless the job failed |
| `GET` | `/api/v1/notifications?unreadOnly=&type=&page=&size=` | notifications, newest first |
| `GET` | `/api/v1/notifications/unread-count` | `{count}` |
| `PATCH` | `/api/v1/notifications/{id}/read`, `/api/v1/notifications/{id}/unread` | read state · `404 NOTIFICATION_NOT_FOUND` |
| `POST` | `/api/v1/notifications/read-all` | `{updated}` |

### Research notebooks (Phase 6 / M2)

| Method | Path | Result |
|--------|------|--------|
| `GET` / `POST` | `/api/v1/notebooks` | list · create `{title, description?}` → `201` |
| `GET` / `PATCH` / `DELETE` | `/api/v1/notebooks/{id}` | detail with sources, index state and tickers · rename `{title, description?, expectedVersion}` (`409 NOTEBOOK_CONFLICT`) · delete |
| `POST` / `DELETE` | `/api/v1/notebooks/{id}/sources`, `/sources/{sourceId}` | add `{documentIds?, messageIds?, noteIds?, filter?}` (`422 NOTEBOOK_SOURCE_LIMIT`) · remove |
| `GET` / `DELETE` | `/api/v1/notebooks/{id}/messages` | conversation · clear |
| `POST` | `/api/v1/notebooks/{id}/ask` | `{question}` → question and answer messages with citations · `422 NOTEBOOK_EMPTY` |
| `GET` / `POST` | `/api/v1/notebooks/{id}/notes` | list · `{kind, ticker?}`: `202` new, `200` reused · `429 NOTE_LIMIT_REACHED` |
| `GET` / `POST` | `/api/v1/notebooks/{id}/notes/{noteId}`, `/retry` | note · `202` retry (`409 NOTE_NOT_RETRYABLE`) |

### Brokerage allocation

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/allocations?brokerage=` | `{brokerage, latest, weeks, reportCount}`: newest report and weekly timeline (newest first, basis `REPORT` or `CHART`, `chartDiffers`); without `brokerage`, the newest report's brokerage |
| `POST` | `/api/v1/allocations/rescan` | local-only; check every library document again: `{scanned, found, unparsed}` |

### Brokerage stock recommendations

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/recommendations?brokerage=TCBS&windowDays=` | `{brokerage, asOf, windowDays, tickers}`: per ticker the latest rating (verbatim), `current`, history (newest first) and up to 5 of the brokerage's PDFs about it; `400 VALIDATION_FAILED` when `windowDays` is outside 1–365 |

### Personal notes (Phase 6 / M3, local-only)

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/notes?kind=&ticker=&q=&page=&size=` | page of notes (`DAILY`, `TICKER`, `THEME`), newest entry first; never a file path |
| `GET` | `/api/v1/notes/overview` | whether the notes folder exists, counts per kind |
| `GET` | `/api/v1/notes/{id}` | note as plain-text sections with their dates · `404 VAULT_NOTE_NOT_FOUND` |
| `POST` | `/api/v1/notes/sync` | read the notes folder: `{rootFound, scanned, added, updated, unchanged, removed, skipped, invalid}` |

### Daily briefs (Phase 5 / M3)

| Method | Path | Result |
|--------|------|--------|
| `GET` | `/api/v1/briefs?portfolioId=&from=&to=&status=&page=&size=` | page of briefs (latest revision of each; `SKIPPED` only when asked for), newest period first |
| `GET` | `/api/v1/briefs/{id}` | sections and items, citations (four dates, page/section, excerpt), pending/omitted sources, limitations, revisions · `404 BRIEF_NOT_FOUND` |
| `POST` | `/api/v1/briefs/generate` | body `{portfolioId?, date?}` · `202` with the job (Location header) · `422 INVALID_BRIEF_PERIOD` · `409 BRIEFS_DISABLED` |
| `GET` | `/api/v1/briefs/jobs/{id}` | job status, attempts, outcome (`CREATED`/`UNCHANGED`/`SKIPPED`), brief id, safe error · `404 BRIEF_JOB_NOT_FOUND` |
| `POST` | `/api/v1/briefs/{id}/regenerate` | `202` with the job; same scope and period, new revision only when inputs changed |

### curl examples

```bash
# Documents
curl -F "file=@report.pdf;type=application/pdf" -F brokerageCompany="SSI Research" \
     -F reportType=STOCK_ANALYSIS -F ticker=VNM http://localhost:8080/api/v1/documents
curl "http://localhost:8080/api/v1/documents?page=0&size=20"
curl -OJ http://localhost:8080/api/v1/documents/<id>/download

# Emails
curl -F "file=@newsletter.eml;type=message/rfc822" http://localhost:8080/api/v1/emails/import
curl "http://localhost:8080/api/v1/emails?q=c%C6%A1%20h%E1%BB%99i"
curl http://localhost:8080/api/v1/emails/<id>/links
curl -X POST http://localhost:8080/api/v1/emails/<id>/links/<linkId>/download
curl http://localhost:8080/api/v1/emails/<id>/links/<linkId>        # poll status
curl http://localhost:8080/api/v1/emails/<id>/documents
curl -X DELETE http://localhost:8080/api/v1/emails/<id>

# Research assistant
curl http://localhost:8080/api/v1/knowledge/status
curl -X POST -H "Content-Type: application/json" \
     -d '{"question":"TCBS đang khuyến nghị gì về cổ phiếu SCS?","brokerage":"TCBS"}' \
     http://localhost:8080/api/v1/research/ask

# Portfolios (Phase 4)
curl -X POST -H "Content-Type: application/json" -d '{"name":"Dài hạn"}' http://localhost:8080/api/v1/portfolios
curl -X POST -H "Content-Type: application/json" \
     -d '{"symbol":"FPT","name":"FPT","instrumentType":"STOCK","exchange":"HOSE"}' http://localhost:8080/api/v1/instruments
curl -X POST -H "Content-Type: application/json" \
     -d '{"instrumentId":"<instrumentId>","type":"OPENING_POSITION","tradeDate":"2026-01-02","quantity":100,"price":95000}' \
     http://localhost:8080/api/v1/portfolios/<id>/transactions
curl http://localhost:8080/api/v1/portfolios/<id>/summary
curl -X POST http://localhost:8080/api/v1/intelligence/portfolios/<id>/impact-assessments
```

## Known limitations

- No authentication, authorization or rate limiting; local single-user use only. No virus scanning.
- PDF validation checks the signature only; malformed or encrypted PDFs are accepted.
- **Opaque click trackers** (other than Amazon SES) cannot be unwrapped. Their links are followed with
  per-hop checks, so the tracker's domain must be added to the allowlist.
- Reports behind a login, or served as an HTML viewer page, fail with a clear "not a PDF" error.
- Classification and extraction rules were tuned on TCBS's newsletter layout and generic patterns.
  Other brokers' templates may need extra keywords. Unrecognised sections stay unstructured, and
  non-recommendation items appear once per language.
- Forwarded emails attached as `message/rfc822` are stored as attachments; they are not parsed as
  separate emails.
- If the process stops between storing an email and importing its PDF attachments, those attachments
  are not imported. Reprocessing from the stored original is a planned feature.
- Orphaned files (failed post-commit deletes, crashes) are not garbage-collected yet.
- The safe HTML preview drops styling, so complex newsletters look plain; the text view is the
  primary reading view.
- **Research assistant:** no OCR (scanned PDFs are skipped); tickers are 3-character codes found by a
  heuristic; the similarity threshold is untuned; answers were only tested with fake models, not with
  a real LLM; no streaming or conversation memory. Details in
  [docs/phase-3-implementation.md](docs/phase-3-implementation.md#known-limitations).
- **Gmail sync:** no authentication (loopback-only boundary), one account, polling instead of push, Testing-mode
  tokens expire weekly, mail matching no rule is not recorded.
  Verified only against a mocked Google API, not a live account. Details in
  [docs/phase-5-milestone-1.md](docs/phase-5-milestone-1.md#known-limitations).
- **Portfolios:** no corporate actions, cash, FX, lots or tax reports; prices are manual; instruments have
  no master data; AI interpretations are constrained and cited but only tested with a scripted model.
  Details in [docs/phase-4-implementation.md](docs/phase-4-implementation.md#known-limitations).
- **Research workflows:** caps are best-effort under concurrent workers; matching is by ticker/alias only (no
  watchlist, sector mapping or ETF constituents); sources imported before the upgrade are processed on request
  only. Verified with mocked services only. Details in
  [docs/phase-5-milestone-2.md](docs/phase-5-milestone-2.md#known-limitations).
- **Daily briefs:** "not yet processed" follows the knowledge index, not the workflow stages; rating conflicts are
  detected only from explicit rating labels; missed periods older than the catch-up window are generated on
  request only. Verified with the scripted model only, not a real LLM. Details in
  [docs/phase-5-milestone-3.md](docs/phase-5-milestone-3.md#known-limitations).

## Next phases

- **Phase 3 — done:** knowledge base, hybrid search and RAG assistant with validated citations.
- **Phase 4 — done:** investor profile and goals, transaction-based portfolios, research matching,
  impact assessments and the portfolio-aware assistant.
- **Phase 5 / Milestone 1 — done:** Gmail connection, source rules, initial and incremental Gmail sync.
- **Phase 5 / Milestone 2 — done:** automated research processing (downloads, indexing, matching, assessments).
- **Phase 5 / Milestone 3 — done:** automated daily investment brief (scheduled and manual, cited, revisioned).
- **Phase 5 / Milestone 4 — done:** Automation Center, runtime settings, AI usage and limits, in-app notifications.
- **Phase 6 / Milestone 1 — done:** investment decision journal (snapshots, evidence, transaction links, revisions).
- **Phase 6 / Milestone 2 — done:** research notebooks (scoped chat with history, cited notes).
- **Phase 6 / Milestone 3 — done:** personal notes as a labelled, citable knowledge source.
- **Phase 6 — later milestones:** thesis monitoring and scheduled reviews of decisions, decision-to-goal links.
- **Later:** live-model evaluation and tuning, OCR, an instrument/ticker master list, corporate actions and cash,
  HNSW index.
- Later: authentication, S3-compatible storage behind the storage ports, Drive ingestion, and delivery of
  notifications outside the app (e-mail, push).
