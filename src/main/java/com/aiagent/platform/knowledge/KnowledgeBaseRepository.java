package com.aiagent.platform.knowledge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeBaseRepository extends JpaRepository<KnowledgeBase, UUID> {

    /** Prefer this over plain {@code findById} + an assumed org check: scoping is enforced by the query itself. */
    Optional<KnowledgeBase> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<KnowledgeBase> findByOrganizationId(UUID organizationId);

    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Used by {@code PlanLimitService#requireKnowledgeBaseCreationAllowed}. */
    long countByOrganizationId(UUID organizationId);
}
