-- Phase 6 / Milestone 4: cash / stock allocation recommendations copied from brokerage reports (TCBS "Báo cáo khuyến nghị
-- phân bổ Tiền mặt — Cổ phiếu"). Values are extracted by rules from page 1 of the stored PDF and never inferred. They are the
-- brokerage's statement, not Investary advice. Derived data: rebuilt from the library PDFs by a rescan.

CREATE TABLE allocation_recommendations (
    id                 UUID           PRIMARY KEY,
    document_id        UUID           NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    brokerage          VARCHAR(200),
    report_date        DATE           NOT NULL,
    stance             VARCHAR(200),
    summary            VARCHAR(2000),
    stock_min          SMALLINT       NOT NULL,
    stock_max          SMALLINT       NOT NULL,
    cash_min           SMALLINT       NOT NULL,
    cash_max           SMALLINT       NOT NULL,
    vnindex_close      NUMERIC(10, 2),
    vnindex_week_pct   NUMERIC(6, 2),
    rsi14              NUMERIC(6, 2),
    extraction_method  VARCHAR(32)    NOT NULL,
    extracted_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),

    CONSTRAINT uk_allocation_recommendations_document UNIQUE (document_id),
    CONSTRAINT ck_allocation_recommendations_bounds CHECK (stock_min BETWEEN 0 AND 100 AND stock_max BETWEEN 0 AND 100
        AND cash_min BETWEEN 0 AND 100 AND cash_max BETWEEN 0 AND 100 AND stock_min <= stock_max AND cash_min <= cash_max),
    CONSTRAINT ck_allocation_recommendations_sums CHECK (stock_min + cash_max = 100 AND stock_max + cash_min = 100)
);

CREATE INDEX ix_allocation_recommendations_date ON allocation_recommendations (brokerage, report_date DESC);

-- The brokerage's own history chart printed in a report (the weeks before it), used only to fill weeks without a report.
CREATE TABLE allocation_history_points (
    recommendation_id  UUID           NOT NULL REFERENCES allocation_recommendations (id) ON DELETE CASCADE,
    week_date          DATE           NOT NULL,
    stock_min          SMALLINT       NOT NULL,
    stock_max          SMALLINT       NOT NULL,

    CONSTRAINT pk_allocation_history_points PRIMARY KEY (recommendation_id, week_date),
    CONSTRAINT ck_allocation_history_points_bounds CHECK (stock_min BETWEEN 0 AND 100 AND stock_max BETWEEN 0 AND 100
        AND stock_min <= stock_max)
);
