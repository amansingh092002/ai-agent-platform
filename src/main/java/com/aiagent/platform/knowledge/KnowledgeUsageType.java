package com.aiagent.platform.knowledge;

/** What a {@link KnowledgeUsageRecord} row's embedding call was for. */
public enum KnowledgeUsageType {
    /** Embedding a document's chunks at ingestion time (see {@code KnowledgeDocumentService}). */
    DOCUMENT_EMBEDDING,
    /** Embedding a visitor's chat message at retrieval time (see {@code RetrievalService}). */
    QUERY_EMBEDDING
}
