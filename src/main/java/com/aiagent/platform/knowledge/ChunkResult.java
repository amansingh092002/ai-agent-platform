package com.aiagent.platform.knowledge;

/** One chunk produced by {@link TextChunker}, not yet persisted or embedded. */
public record ChunkResult(int chunkIndex, String content, Integer pageNumber, int estimatedTokenCount) {
}
