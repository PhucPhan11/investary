# 0015 — Per-row lookups made the Job history page slow (N+1)

## What happened

`GET /api/v1/automation/jobs` took 230–300 ms on a small local database while every other list endpoint answered in
6–40 ms. A search with Ollama stopped took about 6 s and then failed with 502, although the keyword part of the search
could have answered.

## Cause

- `WorkflowService.jobs` built each row with `jobView(job)`, which ran its own `WorkflowStore.find`,
  `AutomationJobQueue.countManualRetries` and `WorkflowSources.title`. For an email the title came from
  `EmailQueryService.get`, which loads the whole message (normalised text), its attachments, link statistics and duplicate
  Message-IDs just to read the subject. That made 6–8 queries per row.
- `HybridSearchService` turned any query-embedding failure into `AiProviderException`, after `EmbeddingService` had retried
  with 2 s and 4 s back-off sleeps.

## Prevention

- List pages batch their lookups: `WorkflowStore.findAll(ids)`, `AutomationJobQueue.countManualRetries(ids)`,
  `WorkflowSources.titles(workflows)` and `EmailQueryService.subjects(ids)` (an id/subject projection with no content).
  The single-job view keeps the per-job path. See "List views" in `backend/CLAUDE.md`.
- Query embeddings are tried once with no retry. A failure pauses them for `investary.knowledge.embedding.down-backoff`
  and search answers lexical-only (`Mode.LEXICAL_ONLY`). Indexing keeps its retries and never consults the pause.

## Detection

- `AutomationCenterIntegrationTest.manualRetriesAreCapped` compares every row of the job list with the single-job view.
- `EmbeddingServiceTest` (no retry for queries, pause and resume) and
  `HybridSearchServiceTest.anEmbeddingFailureFallsBackToLexicalOnly`.
- By hand: `curl -w '%{time_total}'` on the list endpoints. A list endpoint much slower than the others on the same data
  usually means per-row queries.
