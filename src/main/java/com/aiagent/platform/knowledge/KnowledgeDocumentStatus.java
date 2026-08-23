package com.aiagent.platform.knowledge;

/**
 * Lifecycle of a single uploaded document. {@code PENDING} briefly exists only between the
 * metadata row being persisted and processing starting -- since this phase processes documents
 * synchronously within the upload request (see {@code KnowledgeDocumentService}), a client
 * essentially never observes {@code PENDING} in practice, but the state exists for the same
 * reason {@code LlmUsageRecord} keeps a {@code PENDING} status: it is the correct model of the
 * lifecycle regardless of how synchronously today's implementation happens to move through it.
 */
public enum KnowledgeDocumentStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED
}
