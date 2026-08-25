package com.aiagent.platform.lead;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeadRepository extends JpaRepository<Lead, UUID> {

    List<Lead> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<Lead> findByOrganizationIdAndAgentIdOrderByCreatedAtDesc(UUID organizationId, UUID agentId);

    @Query("select l from Lead l where l.organizationId = :organizationId and lower(l.email) = lower(:email)")
    Optional<Lead> findByOrganizationIdAndEmailIgnoreCase(@Param("organizationId") UUID organizationId, @Param("email") String email);

    Optional<Lead> findByOrganizationIdAndPhone(UUID organizationId, String phone);

    /** Used by {@code AddCrmNoteTool} to resolve "the lead from this conversation" -- most-recent first, since a single conversation could in principle have captured more than one distinct lead (e.g. the customer restated a completely different contact method with no overlap). */
    Optional<Lead> findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(UUID organizationId, UUID conversationId);
}
