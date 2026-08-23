package com.aiagent.platform.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The only component that ever reads or writes {@code document_chunks.embedding} -- a {@code
 * vector(1536)} column deliberately not mapped by {@link DocumentChunk}'s JPA mapping (Hibernate
 * has no native pgvector type). Every write/read here goes through native SQL with a {@code
 * ?::vector} cast from a bracketed literal string (e.g. {@code "[0.1,0.2,...]"}), which pgvector
 * accepts directly -- this avoids pulling in a JDBC-level pgvector client library just to bind a
 * {@code float[]} parameter.
 *
 * <p><strong>Tenant isolation is part of the query itself, never applied afterward:</strong>
 * {@link #search} filters on {@code organization_id} and {@code knowledge_base_id} in the same
 * {@code WHERE} clause the {@code ORDER BY ... <=> ...} similarity ranking runs under -- another
 * tenant's rows are never fetched into this process's memory in the first place, let alone
 * filtered out after the fact.
 */
@Repository
public class VectorSearchRepository {

    private final JdbcTemplate jdbcTemplate;

    public VectorSearchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void writeEmbedding(UUID chunkId, float[] embedding) {
        jdbcTemplate.update(
                "UPDATE document_chunks SET embedding = ?::vector WHERE id = ?", toVectorLiteral(embedding), chunkId);
    }

    /**
     * Returns up to {@code topK} chunks ranked by cosine similarity to {@code queryEmbedding},
     * strictly scoped to {@code organizationId} and to one of {@code knowledgeBaseIds} -- both
     * are part of the {@code WHERE} clause below, not applied to the result afterward. Callers
     * apply any similarity-threshold cutoff themselves (see {@code RetrievalService}), matching
     * this phase's "top K, then optional threshold" pipeline ordering.
     */
    public List<SimilarChunk> search(
            UUID organizationId, List<UUID> knowledgeBaseIds, float[] queryEmbedding, int topK) {
        if (knowledgeBaseIds.isEmpty() || topK <= 0) {
            return List.of();
        }

        String placeholders = String.join(",", knowledgeBaseIds.stream().map(id -> "?").toArray(String[]::new));
        String sql = "SELECT id, document_id, knowledge_base_id, chunk_index, content, page_number, "
                + "1 - (embedding <=> ?::vector) AS similarity "
                + "FROM document_chunks "
                + "WHERE organization_id = ? AND knowledge_base_id IN (" + placeholders + ") AND embedding IS NOT NULL "
                + "ORDER BY embedding <=> ?::vector "
                + "LIMIT ?";

        String vectorLiteral = toVectorLiteral(queryEmbedding);
        List<Object> params = new ArrayList<>();
        params.add(vectorLiteral);
        params.add(organizationId);
        params.addAll(knowledgeBaseIds);
        params.add(vectorLiteral);
        params.add(topK);

        return jdbcTemplate.query(
                sql,
                params.toArray(),
                (rs, rowNum) -> new SimilarChunk(
                        (UUID) rs.getObject("id"),
                        (UUID) rs.getObject("document_id"),
                        (UUID) rs.getObject("knowledge_base_id"),
                        rs.getInt("chunk_index"),
                        rs.getString("content"),
                        (Integer) rs.getObject("page_number"),
                        rs.getDouble("similarity")));
    }

    private String toVectorLiteral(float[] embedding) {
        StringBuilder builder = new StringBuilder(embedding.length * 8).append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(embedding[i]);
        }
        return builder.append(']').toString();
    }
}
