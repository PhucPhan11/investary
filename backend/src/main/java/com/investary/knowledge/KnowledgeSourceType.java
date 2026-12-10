package com.investary.knowledge;

/**
 * Kinds of source the knowledge base indexes. Research items are not a source: they are derived from
 * email text that is already indexed, so indexing them would count the same evidence twice.
 */
public enum KnowledgeSourceType {
    DOCUMENT("document_id"),
    EMAIL("source_message_id"),
    /**
     * The user's own markdown note (module {@code vault}). Searchable and citable, but never brokerage material: it is left
     * out of daily briefs and research workflows, and the prompt presents it as the user's note.
     */
    NOTE("vault_note_id");

    private final String column;

    KnowledgeSourceType(String column) {
        this.column = column;
    }

    /** The {@code knowledge_sources} column that references a source of this type. */
    public String column() {
        return column;
    }
}
