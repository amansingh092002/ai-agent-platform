package com.aiagent.platform.knowledge.extraction;

/** Thrown by a {@link DocumentTextExtractor} for any parsing failure -- malformed/corrupt/unreadable input. Never carries the underlying library's raw message verbatim to a client (see {@code KnowledgeDocumentService}). */
public class DocumentExtractionException extends RuntimeException {

    public DocumentExtractionException(String message, Throwable cause) {
        super(message, cause);
    }

    public DocumentExtractionException(String message) {
        super(message);
    }
}
