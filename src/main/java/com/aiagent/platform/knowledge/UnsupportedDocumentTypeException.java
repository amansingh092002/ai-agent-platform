package com.aiagent.platform.knowledge;

/** Thrown when an upload's content type isn't one of {@link SupportedContentTypes#ALL}. */
public class UnsupportedDocumentTypeException extends RuntimeException {

    public UnsupportedDocumentTypeException() {
        super("Unsupported document type -- only PDF, plain text, and Markdown are accepted");
    }
}
