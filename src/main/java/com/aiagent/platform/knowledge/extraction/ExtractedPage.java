package com.aiagent.platform.knowledge.extraction;

/**
 * One page's worth of extracted, raw text. {@code pageNumber} is 1-based and {@code null} for
 * formats with no page concept (plain text, Markdown) -- {@link
 * com.aiagent.platform.knowledge.TextChunker} carries it through onto every {@code DocumentChunk}
 * it produces from this page so retrieval results can cite "page 4" when available.
 */
public record ExtractedPage(Integer pageNumber, String text) {
}
