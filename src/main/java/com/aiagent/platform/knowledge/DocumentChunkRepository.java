package com.aiagent.platform.knowledge;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Plain JPA CRUD over {@link DocumentChunk} -- everything except the {@code embedding} column
 * itself, which only {@link VectorSearchRepository} ever touches (native SQL). Deleting a
 * document's chunks (e.g. before re-processing after a fix) cascades the embedding column too,
 * since it's a real column on the same row, not a separate table.
 */
public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, UUID> {

    List<DocumentChunk> findByDocumentIdOrderByChunkIndexAsc(UUID documentId);

    long countByDocumentId(UUID documentId);

    void deleteByDocumentId(UUID documentId);
}
