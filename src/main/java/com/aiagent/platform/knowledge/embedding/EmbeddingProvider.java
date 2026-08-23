package com.aiagent.platform.knowledge.embedding;

import com.aiagent.platform.knowledge.EmbeddingProviderType;
import java.util.List;

/**
 * Abstraction every embedding integration implements -- the RAG pipeline (document ingestion and
 * query-time retrieval alike) depends only on this interface, never on a provider SDK/HTTP
 * client type directly, exactly matching how {@code
 * com.aiagent.platform.llm.LlmProvider} decouples chat completions from a specific provider.
 *
 * <p>Every vector this platform stores or searches against must have come from the SAME
 * provider/model/dimensionality -- see {@link #DIMENSIONS} -- since {@code document_chunks
 * .embedding} is a fixed {@code vector(1536)} column (see the V14 migration).
 */
public interface EmbeddingProvider {

    /** The single embedding dimensionality this entire platform is configured for -- see the V14 migration's {@code vector(1536)} column. */
    int DIMENSIONS = 1536;

    EmbeddingProviderType getProviderType();

    String getModel();

    /**
     * Implementations MUST NOT throw for normal input (even unusual/empty-ish text) -- only for
     * genuine failures (network, auth, malformed response, missing configuration), which must
     * surface as {@link EmbeddingProviderException} so callers can record a failed usage record
     * and, for document ingestion, mark the document {@code FAILED} rather than silently
     * completing it with missing embeddings.
     */
    EmbeddingResult generateEmbedding(String text);

    /**
     * Batched by default via a simple loop; a real network-backed provider (see {@link
     * OpenAiEmbeddingProvider}) overrides this to make one HTTP round-trip for the whole batch
     * instead of one per text -- meaningfully cheaper/faster for a multi-chunk document.
     */
    default List<EmbeddingResult> generateEmbeddings(List<String> texts) {
        return texts.stream().map(this::generateEmbedding).toList();
    }
}
