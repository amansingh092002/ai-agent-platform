package com.aiagent.platform.knowledge.extraction;

import java.io.IOException;
import java.io.InputStream;

/**
 * Extracts plain text from one supported document format. The application/business layer (see
 * {@code KnowledgeDocumentService}) depends only on this interface and picks the implementation
 * whose {@link #supports} matches the upload's content type -- never a parsing library type
 * directly. Extraction is kept strictly separate from chunking (see {@code TextChunker}): an
 * extractor's only job is "bytes in, plain text out," never text splitting.
 */
public interface DocumentTextExtractor {

    boolean supports(String contentType);

    /**
     * Implementations must throw {@link DocumentExtractionException} (never let a
     * library-specific exception escape) for any parsing failure -- malformed/corrupt input is
     * ordinary, expected caller error, not a server fault, and {@code
     * KnowledgeDocumentService} maps it to the document's {@code FAILED} status with a safe
     * message.
     */
    ExtractedText extract(InputStream content) throws IOException;
}
