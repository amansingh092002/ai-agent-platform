package com.aiagent.platform.knowledge;

/** Thrown when an upload exceeds {@code app.knowledge.upload.max-file-size-bytes}. */
public class DocumentTooLargeException extends RuntimeException {

    public DocumentTooLargeException(long maxFileSizeBytes) {
        super("The uploaded file exceeds the maximum allowed size of " + maxFileSizeBytes + " bytes");
    }
}
