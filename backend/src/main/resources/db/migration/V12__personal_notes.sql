-- Phase 6 / Milestone 3: personal notes. Markdown notes the user keeps (for example daily market notes, one file per
-- ticker and per theme) are copied into the notes root and become a third knowledge source type, NOTE. They are the
-- user's own derived notes, never brokerage material: they are excluded from daily briefs and research workflows.
-- The files in the notes root are the originals; these rows are derived and rebuilt by a sync.

CREATE TABLE vault_notes (
    id              UUID           PRIMARY KEY,
    relative_path   VARCHAR(500)   NOT NULL,
    kind            VARCHAR(16)    NOT NULL,
    title           VARCHAR(500)   NOT NULL,
    ticker          VARCHAR(15),
    note_date       DATE,
    content         TEXT           NOT NULL,
    content_sha256  VARCHAR(64)    NOT NULL,
    entry_count     INTEGER        NOT NULL DEFAULT 0,
    imported_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),

    CONSTRAINT uk_vault_notes_path UNIQUE (relative_path),
    CONSTRAINT ck_vault_notes_kind CHECK (kind IN ('DAILY', 'TICKER', 'THEME')),
    CONSTRAINT ck_vault_notes_ticker CHECK ((kind = 'TICKER') = (ticker IS NOT NULL)),
    CONSTRAINT ck_vault_notes_entries CHECK (entry_count >= 0)
);

CREATE INDEX ix_vault_notes_kind_date ON vault_notes (kind, note_date DESC);

-- Knowledge index: a note is a source like a document or an email.
ALTER TABLE knowledge_sources ADD COLUMN vault_note_id UUID REFERENCES vault_notes (id) ON DELETE CASCADE;
ALTER TABLE knowledge_sources ADD CONSTRAINT uk_knowledge_sources_note UNIQUE (vault_note_id);
ALTER TABLE knowledge_sources DROP CONSTRAINT ck_knowledge_sources_type;
ALTER TABLE knowledge_sources ADD CONSTRAINT ck_knowledge_sources_type CHECK (source_type IN ('DOCUMENT', 'EMAIL', 'NOTE'));
ALTER TABLE knowledge_sources DROP CONSTRAINT ck_knowledge_sources_reference;
ALTER TABLE knowledge_sources ADD CONSTRAINT ck_knowledge_sources_reference CHECK (
    (source_type = 'DOCUMENT' AND document_id IS NOT NULL AND source_message_id IS NULL AND vault_note_id IS NULL)
    OR (source_type = 'EMAIL' AND source_message_id IS NOT NULL AND document_id IS NULL AND vault_note_id IS NULL)
    OR (source_type = 'NOTE' AND vault_note_id IS NOT NULL AND document_id IS NULL AND source_message_id IS NULL));

-- A note's chunks are dated by the entry they come from (the daily note date or the dated heading of an entry).
ALTER TABLE knowledge_chunks DROP CONSTRAINT ck_knowledge_chunks_date_basis;
ALTER TABLE knowledge_chunks ADD CONSTRAINT ck_knowledge_chunks_date_basis CHECK (date_basis IN ('PUBLISHED', 'EMAIL_SENT', 'NOTE_ENTRY'));

-- Notebooks may hold notes; citations keep their copies when a note is deleted.
ALTER TABLE notebook_sources ADD COLUMN vault_note_id UUID REFERENCES vault_notes (id) ON DELETE CASCADE;
ALTER TABLE notebook_sources DROP CONSTRAINT ck_notebook_sources_one;
ALTER TABLE notebook_sources ADD CONSTRAINT ck_notebook_sources_one CHECK (
    (document_id IS NOT NULL)::int + (source_message_id IS NOT NULL)::int + (vault_note_id IS NOT NULL)::int = 1);
CREATE UNIQUE INDEX ux_notebook_sources_note ON notebook_sources (notebook_id, vault_note_id) WHERE vault_note_id IS NOT NULL;

ALTER TABLE notebook_citations ADD COLUMN vault_note_id UUID REFERENCES vault_notes (id) ON DELETE SET NULL;
ALTER TABLE notebook_citations DROP CONSTRAINT ck_notebook_citations_type;
ALTER TABLE notebook_citations ADD CONSTRAINT ck_notebook_citations_type CHECK (source_type IN ('DOCUMENT', 'EMAIL', 'NOTE'));
