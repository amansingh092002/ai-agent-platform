package com.aiagent.platform.knowledge;

import java.util.UUID;

/** One row returned by {@link VectorSearchRepository#search}, already tenant-scoped by the query itself. {@code similarity} is cosine similarity in [-1, 1] (1 = identical). */
public record SimilarChunk(
        UUID chunkId, UUID documentId, UUID knowledgeBaseId, int chunkIndex, String content, Integer pageNumber, double similarity) {
}
