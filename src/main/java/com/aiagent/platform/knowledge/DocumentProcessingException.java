package com.aiagent.platform.knowledge;

/** Thrown for a processing-pipeline failure that isn't extraction- or embedding-specific (e.g. no text found, storage failure, mismatched embedding count). Its message is always safe to surface -- see {@code KnowledgeDocumentService#safeErrorMessage}. */
public class DocumentProcessingException extends RuntimeException {

    public DocumentProcessingException(String message) {
        super(message);
    }

    public DocumentProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}
