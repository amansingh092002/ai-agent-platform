package com.aiagent.platform.knowledge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {

    Optional<KnowledgeDocument> findByIdAndKnowledgeBaseId(UUID id, UUID knowledgeBaseId);

    List<KnowledgeDocument> findByKnowledgeBaseIdOrderByCreatedAtDesc(UUID knowledgeBaseId);

    /** Duplicate-upload detection, scoped per knowledge base -- see {@code KnowledgeDocumentService}. */
    Optional<KnowledgeDocument> findByKnowledgeBaseIdAndChecksum(UUID knowledgeBaseId, String checksum);

    long countByKnowledgeBaseId(UUID knowledgeBaseId);

    /** Total documents across every knowledge base the organization owns -- {@link KnowledgeDocument} has no direct {@code organizationId} column (only {@code knowledgeBaseId}), so this joins through {@code KnowledgeBase} rather than requiring a schema change. Used by {@code PlanLimitService#requireDocumentUploadAllowed}. */
    @Query("select count(d) from KnowledgeDocument d where d.knowledgeBaseId in "
            + "(select kb.id from KnowledgeBase kb where kb.organizationId = :organizationId)")
    long countByOrganizationId(@Param("organizationId") UUID organizationId);
}
