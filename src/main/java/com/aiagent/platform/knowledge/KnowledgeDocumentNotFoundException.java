package com.aiagent.platform.knowledge;

/** Thrown when a document doesn't exist, or exists but doesn't belong to the knowledge base scoping the request -- indistinguishable, by design. */
public class KnowledgeDocumentNotFoundException extends RuntimeException {

    public KnowledgeDocumentNotFoundException() {
        super("Document not found");
    }
}
