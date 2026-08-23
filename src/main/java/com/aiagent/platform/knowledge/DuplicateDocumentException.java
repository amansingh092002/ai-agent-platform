package com.aiagent.platform.knowledge;

/** Thrown when an upload's content checksum matches a document already in the same knowledge base -- see {@code KnowledgeDocumentService}'s cost-control reasoning. */
public class DuplicateDocumentException extends RuntimeException {

    public DuplicateDocumentException() {
        super("This exact file has already been uploaded to this knowledge base");
    }
}
