# Backend notes (Spring Boot 4.1 · Java 21)

Run everything with `./mvnw` and `JAVA_HOME` pointing at JDK 21 (see `../AGENTS.md`).

## Version-specific APIs (Boot 4 / Jackson 3 / Testcontainers 2 / Hibernate 7)

Older examples on the web will not compile here. Use:

| Need | Use |
|---|---|
| Web MVC slice test | `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest` / `AutoConfigureMockMvc` |
| Mock a bean in a slice test | `org.springframework.test.context.bean.override.mockito.MockitoBean` |
| Jackson | `tools.jackson.databind.*` (`JsonMapper`, `JsonNode`), **not** `com.fasterxml.jackson.databind` |
| Postgres container | `org.testcontainers.postgresql.PostgreSQLContainer` (non-generic) + `@ServiceConnection` |
| Unknown sort property | `org.springframework.data.core.PropertyReferenceException` |
| Flyway auto-config | needs `spring-boot-starter-flyway` (`flyway-core` alone does nothing) |
| Starters | `spring-boot-starter-webmvc`, `spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test` |
| HTTP statuses | `HttpStatus.UNPROCESSABLE_CONTENT`, `HttpStatus.CONTENT_TOO_LARGE` |

## Persistence

- Entities use `@GeneratedValue(strategy = GenerationType.UUID)`. Source/original columns are
  `updatable = false`.
- `jsonb` columns map as `String` with `columnDefinition = "jsonb"` and `@ColumnTransformer(write = "?::jsonb")`
  (see `research/extraction/ResearchItem.java`). Serialize with the injected `JsonMapper`.
- Enum-like columns are `VARCHAR` with a `CHECK` constraint in the migration, and `@Enumerated(STRING)`.
- Cross-module references are plain `UUID` columns with database foreign keys, not JPA relations.
- Bulk JDBC work (job claims, statistics, provenance) uses `NamedParameterJdbcTemplate`.
- File side effects after a DB change go through `common.tx.AfterCommit.run(...)`.

## Tests

- Unit tests: plain JUnit 5 + Mockito + AssertJ.
- Web layer: `@WebMvcTest(Controller.class)` with `@MockitoBean` services. Assert `$.code` on problem responses.
- Integration:
  - Use `@SpringBootTest` + `@Testcontainers(disabledWithoutDocker = true)` + `@Container @ServiceConnection`.
  - Give each test class its own temp storage via `@DynamicPropertySource`.
  - `src/test/resources/application.properties` keeps storage under the temp dir and turns the
    download worker **off**.
- If a test enables `investary.download.worker.enabled=true`, annotate the class
  `@DirtiesContext(classMode = AFTER_CLASS)` (see `docs/failures/0004-integration-test-background-worker.md`).
- External HTTP is mocked with WireMock (`WireMockExtension`). Local tests must explicitly allow
  `allow-http`, `allow-private-networks`, `allow-any-port` and `additional-allowed-domains=localhost`.
- EML fixtures: `src/test/resources/eml/` (synthetic only), or build them in code with `com.investary.email.TestEmails`.
- PDF bytes for tests: `com.investary.document.TestPdfs`.
- `ArchitectureTest` enforces module boundaries. Fix the dependency; never weaken the test.

## Knowledge base / AI (Phase 3)

- Spring AI 2.0: `org.springframework.ai.embedding.EmbeddingModel`, `org.springframework.ai.chat.model.ChatModel`,
  `org.springframework.ai.retry.NonTransientAiException`. Inject models via `ObjectProvider` (they may be absent).
- Vectors are written as text with `cast(:param as vector)` (`PgVectors`); no pgvector JDBC type.
- Container tests use `com.investary.TestDatabase.container()` (pgvector image), **not** `postgres:*`.
- Knowledge tests: `@Import(FakeAiConfiguration.class)` + `@TestPropertySource(locations = "classpath:fake-ai.properties")`;
  run indexing synchronously with `KnowledgeTestSupport.indexAll(queue, processor)`; data from
  `SyntheticResearchCorpus` and `TestResearchPdfs`.
- Classes with two constructors (a test seam) need `@Autowired` on the injection constructor.
- Java text blocks strip trailing spaces and leading indentation: never end a text block with `where ` and
  concatenate a condition, and put `" " +` before a text block appended to another string
  (see `docs/failures/0007-text-block-sql-trailing-space.md`).

## Portfolios and intelligence (Phase 4)

- `text[]` columns map as `String[]` with `@JdbcTypeCode(SqlTypes.ARRAY)` and `columnDefinition = "text[]"`
  (see `portfolio/domain/Instrument.java`).
- Money: `BigDecimal` with `HoldingCalculator.MC` (`DECIMAL128`); round only in `Money`. Avoid
  `BigDecimal.divide` without a `MathContext` (non-terminating expansions throw), also in tests.
- "Today" for trades and prices is the Asia/Ho_Chi_Minh date (`PortfolioQueryService.today()`); do not use
  `@PastOrPresent` for those dates, it uses the JVM zone.
- Model calls outside the knowledge assistant go through `knowledge.assistant.ChatGateway`; never call a
  `ChatModel` inside a database transaction (`ImpactAssessmentService` saves with `TransactionTemplate`).
- Intelligence tests: `IntelligenceTestData` for unit tests; `IntelligenceIntegrationTest` indexes the
  synthetic corpus and scripts the model from the prompt's `<holding>` / `<source>` elements.

## Security defaults

- No authentication (single-user, local). The server binds to loopback by default
  (`server.address`, `INVESTARY_SERVER_ADDRESS`); never change that default to all-interfaces.
- Credential, personal and expensive-maintenance endpoints are local-only via `LocalOnlyRequestFilter.PROTECTED_PREFIXES`
  (Gmail integrations, automation, notifications, brief jobs, notes, allocations rescan, knowledge reindex). Add any
  new credential-bearing or costly state-changing endpoint to that set.
- `common.config.SecurityHeadersFilter` adds nosniff / anti-framing / referrer headers to every `/api/**` response; the
  email HTML preview is excluded from anti-framing because it renders in a sandboxed iframe with its own CSP.
- Actuator exposes only `/health` (no discovery index, no details). Keep it that way.

## List views

- Build list pages with batched lookups (one query per lookup per page), never a per-row service call. In particular
  never call `EmailQueryService.get` for a title: use `EmailQueryService.subjects(ids)` (see
  `docs/failures/0015-n-plus-one-job-history.md`).

## Validation gotcha

`@ModelAttribute` records stop at the first binding failure. An invalid enum means the other field
errors are not reported in the same response. This is expected; see `DocumentControllerTest`.

## Gmail integration (Phase 5 / Milestone 1)

- Module `automation`: Google HTTP clients in `automation/google/` (`GoogleHttp` = `RestClient` over the JDK client),
  token encryption and OAuth state in `automation/security/`, sync engine in `automation/application/GmailSyncRunner.java`.
- Gmail state uses JDBC stores (`GmailAccountStore`, `GmailSyncRunStore`, `GmailMessageStore`); only source rules
  are a JPA entity. Cursor and status writes of a running sync must keep the `sync_lock_token = :token` guard.
- Container tests: `automation/GmailSyncIntegrationTest.java` points `investary.gmail.*-uri` / `api-base-url` at
  WireMock. Static `WireMock.get` and `WireMock.post` clash with MockMvc's; call them as `WireMock.get(...)`.
- Tests that enable the Gmail scheduler need `@DirtiesContext`; it is off in `src/test/resources/application.properties`.

## Research workflows (Phase 5 / Milestone 2)

- Engine in `automation/application/workflow/`: one `StageHandler` per `JobType`, `WorkflowJobProcessor`
  applies results (token-guarded), `WorkflowService` starts/re-opens workflows and listens to
  `EmailImportedEvent`, `DocumentUploadedEvent` and `ReportDownloadedEvent`. State in `WorkflowStore` and
  `AutomationJobQueue` (JDBC).
- A handler returns `Done`, `Wait` (waiting on another worker; uses no attempt) or `Failed`; it must not open a
  transaction or write job state itself.
- `ChatGateway` and `EmbeddingService` take the shared `AiConcurrencyLimits`; unit tests pass
  `AiConcurrencyLimits.unlimited()`.
- Container tests: `automation/ResearchWorkflowIntegrationTest.java` (WireMock brokerage + fake models). Drive all
  workers with `WorkflowTestSupport.runAll()`; `investary.workflow.wait-poll` and `retry-backoff` are 1ms in tests.
- Safe error summaries and the shared backoff live in `common.error.ErrorSummaries` (`FailureClassifier` delegates).

## Daily briefs (Phase 5 / Milestone 3)

- In `intelligence/application/Brief*.java`: `BriefScheduler` (due periods), `BriefJobWorker`, `BriefJobProcessor`
  (token-guarded writes), `BriefGenerator` (no transaction), `BriefEvidenceCollector`, `BriefComposer`,
  `BriefValidator`, `BriefPrompts`, `BriefPeriods` (cron + zone). JDBC state in `BriefJobQueue` and `BriefStore`.
- Selection uses `knowledge.search.ResearchAvailabilityService` (`first_indexed_at` window, pending sources).
- Array parameters are passed as text literals with `cast(:p as text[])`; do not bind Java arrays.
- Container test: `intelligence/BriefIntegrationTest.java` uses a `@Primary` mutable test `Clock`, sets
  `first_indexed_at` / `uploaded_at` with SQL to place sources in periods, and drives jobs with `claim` + `process`.
  The brief worker is off in `src/test/resources/application.properties`.
- Unit tests: `BriefPeriodsTest` (zones, DST), `BriefValidatorTest` (citations, trading text, conflicts),
  `BriefGeneratorTest` (timeouts, provider failure, SKIP mode, unchanged inputs).

## Automation Center (Phase 5 / Milestone 4)

- Runtime settings: `common.settings.RuntimeSettings` + one `SettingsContributor` per owning module
  (`automation.application.settings.AutomationSettings`, `intelligence.application.BriefSettings`,
  `knowledge.usage.AiSettings`). Consumers call the module's effective accessors (`settings.workflow()`,
  `settings.gmailSync()`, `briefSettings.current()`); an override missing means the `@ConfigurationProperties` value.
  Tests that write `app_settings` with SQL must call `RuntimeSettings.invalidate()` (5 s cache).
- Notifications: `automation.application.notification` (`NotificationRules` pure, `NotificationTriggers` gathers
  facts, `NotificationService` stores with `on conflict (dedup_key) do nothing`). Intelligence publishes
  `BriefGeneratedEvent`, `BriefJobFailedEvent`, `ImpactAssessmentCreatedEvent` with `AfterCommit`.
- `AutomationJobQueue` result writes are CTEs that also update `automation_job_attempts`; keep the token guard.
- AI usage: `ChatGateway` / `EmbeddingService` record into `ai_usage_daily` through `AiUsageService` (pass a purpose).
- `select max(...)` returns one row with null: use `queryForObject(..., Timestamp.class)`, not `query(...).stream()`.
- Container test: `automation/AutomationCenterIntegrationTest.java`.

## Decision journal (Phase 6 / Milestone 1)

- Module `journal`: `DecisionService` (writes: version check, `saveAndFlush` mapping
  `ObjectOptimisticLockingFailureException` to `DECISION_CONFLICT`, then one `DecisionRevision`), `DecisionQueryService`
  (list via JPA `Specification`, detail, history), `DecisionSnapshotFactory` (pure; copies query-service views),
  `EvidenceResolver` (source lookups and copies; citation availability via `ChunkLookupService.currentHashes`).
- Lookups added for it: `PortfolioQueryService.transactions(ids)`, `ResearchQueryService.researchItem(id)`,
  `ChunkLookupService.chunk(id)`, `PromptBuilder.location(pageStart, pageEnd, section)`.
- `decision_revisions` and `decision_portfolio_snapshots` have a trigger rejecting UPDATE/DELETE unless the parent decision
  is already gone, so `delete from investment_decisions` (test clean-up) still cascades. Their entities are `@Immutable`.
- Evidence reference columns are `updatable = false`: the database nulls them on source deletion.
- Container test: `journal/DecisionJournalIntegrationTest.java` loads `SyntheticResearchCorpus` once per class (static flag)
  for real chunks and assessments; the concurrency case calls `DecisionService.update` from two threads.

## Research notebooks (Phase 6 / Milestone 2)

- Module `notebook`: `NotebookService` (notebooks, sources; filters resolved once via
  `ResearchAvailabilityService.matching`), `NotebookChatService` (scoped `ResearchAssistantService.ask` with
  `PromptBuilder.PriorTurn` history), `NoteService` (fingerprint, reuse, daily cap), `NoteJobProcessor` (no transaction
  around the model; token-guarded completion), `NoteEvidenceCollector`, `NotePrompts`, `NoteComposer` (pure; per-item
  `CitationValidator`, `TradingLanguage`), `NoteWorker`. JDBC state in `NotebookStore` and `NoteQueue`.
- Scoping lives in `knowledge`: `SearchFilters.scopedTo(documentIds, messageIds)`; an empty scope returns no hits.
  UUID arrays are bound as text literals with `cast(:p as uuid[])` (`HybridSearchService.uuidArray`).
- `ArchitectureTest.ALLOWED` uses `Map.ofEntries` (more than ten modules).
- Container test: `notebook/NotebookIntegrationTest.java` loads `SyntheticResearchCorpus` once, scripts the model from the
  prompt's `<source>` elements and `G1: S1` group lines, and drives notes with `NoteQueue.claim` + `NoteJobProcessor.process`.
  The note worker is off in `src/test/resources/application.properties`.

## Personal notes (Phase 6 / Milestone 3)

- Module `vault`: `VaultFiles` (notes folder listing with path checks), `MarkdownNoteParser` (pure; sections and dates),
  `VaultSyncService` (hash sync, `NotesChangedEvent` after commit, no deletes when the folder is missing),
  `VaultQueryService`, `VaultNoteStore` (JDBC). `knowledge` loads notes in `SourceLoader.noteSource` and re-queues them in
  `NoteIndexListener`.
- Source type `NOTE` references `vault_note_id`; `KnowledgeSourceType.column()` gives the column, so new SQL should use it
  instead of a DOCUMENT/EMAIL ternary. Any `coalesce(document_id, source_message_id)` must include `vault_note_id`.
- Research-only callers (briefs, matching, portfolio assistant) must exclude notes: `SearchFilters.withoutNotes()` or a
  `source_type in ('DOCUMENT', 'EMAIL')` condition.
- Container test: `vault/VaultIntegrationTest.java` copies `src/test/resources/notes` into a temp notes root
  (`investary.vault.root`) and indexes with `KnowledgeTestSupport`.

## Brokerage allocation (ADR 0018)

- `research/allocation/`: `AllocationPageReader` (PDFBox page 1 as positioned `PageText`, runs merged per line),
  `AllocationReportParser` (pure; `NotAllocation` / `Unparsed` / `Parsed`), `AllocationStore` (JDBC). The service and
  views are `research/application/AllocationService.java` and `AllocationViews.java`; the controller is
  `research/api/AllocationController.java`.
- `AllocationService` listens to `DocumentUploadedEvent` for every origin and swallows failures (ids-only logging).
- Tests: `AllocationReportParserTest` (synthetic `PageText` layouts); `AllocationIntegrationTest` builds PDFs with
  `TestAllocationPdfs` (Liberation Sans, text at known positions, `y` from the top).
