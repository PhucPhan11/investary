# ADR 0018 — Brokerage cash / stock allocation read deterministically from weekly reports

## Status

Accepted.

## Context

TCBS publishes a weekly PDF, "Báo cáo khuyến nghị phân bổ Tiền mặt — Cổ phiếu". Its first page gives:
- the report date;
- a stance (for example "DUY TRÌ VỊ THẾ CỔ PHIẾU") with a one-line summary;
- the recommended split (for example 70–80% stocks / 20–30% cash);
- a VN-Index line (close, weekly change, RSI(14));
- an 8-week history chart, with ranges printed above the week labels.

The reports reach the library as links in TCBS emails, but not every week's report is in the library. The user wanted
a page that shows the recommended split and how it changed.

## Decision

- **Deterministic extraction, no model.** `research/allocation/AllocationPageReader` reads page 1 with PDFBox as
  positioned text. `AllocationReportParser` (pure) copies the values from that text:
  - it recognises a report by its page title, never its file name;
  - it takes the split from the ranges printed above the "CỔ PHIẾU" / "TIỀN MẶT" labels and/or from the headline
    "70–80% Cổ phiếu / 20–30% Tiền mặt". When both are present they must agree;
  - both ranges must be valid, and stock and cash must add up to 100% at both ends.

  A report that fails any check stores nothing (`Unparsed`). Nothing is guessed. Stance and summary are copied verbatim.
- **History from the report's own chart, only when it can be read without guessing.** Each chart range is matched to
  the week label below it by x-centre. The chart is used only when:
  - every label has exactly one range;
  - the last label is the report's own date;
  - the weeks increase.

  Otherwise the report is stored without history. The year of a `dd/MM` label comes from the report date: a label in a
  later month than the report belongs to the previous year.
- **The week's own report wins.**
  - `GET /api/v1/allocations` merges the weeks. Each stored report gives its own week (`REPORT`).
  - A week with no report in the library takes the range from the newest report whose chart covers it (`CHART`), with
    that report's date and document id.
  - When a later chart disagrees with a week's own report, the report's value is kept and `chartDiffers` is set.
- **Owned by `research`.** The PDF stays in `document`; `research` reads it through `DocumentService.download` and
  stores `allocation_recommendations` / `allocation_history_points` (V13, cascade on document delete).
  - Every new PDF is checked on `DocumentUploadedEvent`, whatever its origin. A failure is logged with ids only and
    never fails the upload.
  - `POST /api/v1/allocations/rescan` (local-only) checks the whole library again, for older reports or after a parser
    change.
- **Third-party opinion.** The page and the Dashboard card say that the figures are TCBS's recommendation, not
  Investary's advice, and link each value to its PDF. Chart-derived weeks are labelled as such.

## Consequences

- The parser is TCBS-format specific (labels, headline, chart band between "LỊCH SỬ KHUYẾN NGHỊ" and "YẾU TỐ"). Another
  brokerage's or a redesigned report comes out `Unparsed` or not detected; extending it means a new rule set and a new
  `extraction_method`.
- There is no comparison with the user's actual cash share: portfolios do not track cash yet.
- Missing weekly reports are never fetched by building URLs; only links from emails are downloaded (`UrlPolicy`).

## Alternatives considered

- **Ask the model to read the report:** not deterministic, needs a provider (none is configured locally) and could
  invent figures. Rejected.
- **Read the split from the user's personal notes:** derived text, and notes are never presented as brokerage material
  (ADR 0017). Rejected.
- **Detect by file name** (`*_BaoCao_Phan_Bo_Tien_Mat_Co_Phieu.pdf`): breaks on renamed uploads. Rejected.
