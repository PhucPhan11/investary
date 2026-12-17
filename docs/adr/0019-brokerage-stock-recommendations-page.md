# ADR 0019 — Brokerage stock recommendations page from extracted email items

## Status

Accepted.

## Context

TCBS newsletters carry a stock recommendation section (`SAB - Chờ mua - …`). Phase 2 already extracts these as
`STOCK_RECOMMENDATION` research items. Each item has the ticker, the rating as written (`structuredData.sourceRecommendation`),
the text, the email date and any translation the email itself published. These items were only visible inside each
email. The user wanted one page showing which stocks TCBS recommends now and what TCBS says about each one.

## Decision

- **No new extraction.** `research/application/RecommendationService` reads the existing items for one brokerage and
  groups them by ticker, newest first. The rating is copied verbatim; if it is missing from the structured data it is
  taken from the title (`TICKER - rating`). It is never normalised, scored or mapped to a buy/sell category. No model call.
- **"Current" is an age window.** A ticker is current when its newest recommendation is at most
  `investary.research.recommendations.current-window-days` (default 30, `INVESTARY_RECOMMENDATIONS_WINDOW_DAYS`, 1–365)
  old, measured with the injected `Clock`. Older tickers stay available behind a toggle. The newsletter does not say when
  a recommendation stops applying, so the page shows the date instead of claiming it is still valid.
- **Links, not copies.** Each ticker links to its email and to up to five of the same brokerage's library PDFs about
  it (`DocumentService.findByTickers`). The PDFs are not parsed (one-click reports differ in layout; see ADR 0018 for
  the cost of a layout-specific parser).
- **Third-party opinion.** The API, page and README say the ratings are TCBS's statement, never Investary's advice.
  A translation is shown only when the source published it, labelled as such (ADR 0014).
- **Display for reading, never rewording.** The page shows one card per ticker. `features/recommendations/recommendation-text.ts`
  structures the text deterministically in the browser: it drops the repeated `TICKER - rating - ` lead-in (only when it
  names the shown ticker and rating), splits sentences into bullets, sets off sentences in TCBS's own voice
  (`Chúng tôi …`, `We …`) under "TCBS's view", and emphasises figures. Joining the pieces gives back the source text.
  The page has search and a rating filter (exact source wording), and a "Previously: …" line when the latest rating
  differs from the one before (exact string compare). Ratings never get a colour or category.
- **Card colours are newsletter facts.** Each stock is a separate card, coloured by a status computed from stored dates
  and ratings only. The first that applies wins:
  - *rating changed:* it differs from the previous newsletter;
  - *new:* published at most 7 days before the server's `asOf`;
  - *current:* inside the window;
  - *older:* everything else.
  The palette avoids green, red and amber, the rating badge stays neutral, and a legend says the colours are not a
  signal.
- `GET /api/v1/recommendations` is read-only and, like `GET /api/v1/allocations`, is not local-only.

## Consequences

- The page covers only tickers that a newsletter states as `TICKER - rating - text` with a known rating phrase. Ratings
  that appear only in PDFs (target prices, one-click reports) are not shown.
- Other brokerages work through the `brokerage` parameter once their emails produce recommendation items; the UI asks for
  TCBS only.

## Alternatives considered

- **Parse the one-click PDFs for rating and target price:** wider coverage, but a new TCBS-layout parser. Deferred.
- **Ask a model to summarise each stock's view:** not deterministic and could invent figures. Rejected.
