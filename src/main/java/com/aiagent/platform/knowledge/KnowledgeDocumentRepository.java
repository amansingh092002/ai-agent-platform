package com.aiagent.platform.knowledge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {

    Optional<KnowledgeDocument> findByIdAndKnowledgeBaseId(UUID id, UUID knowledgeBaseId);

    List<KnowledgeDocument> findByKnowledgeBaseIdOrderByCreatedAtDesc(UUID knowledgeBaseId);

    /** Duplicate-upload detection, scoped per knowledge base -- see {@code KnowledgeDocumentService}. */
    Optional<KnowledgeDocument> findByKnowledgeBaseIdAndChecksum(UUID knowledgeBaseId, String checksum);

    long countByKnowledgeBaseId(UUID knowledgeBaseId);
}
