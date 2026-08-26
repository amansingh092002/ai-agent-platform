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

    /** Prefer this over plain {@code findById} + an assumed organization check: scoping is enforced by the query itself -- see {@code LeadService#updateStatus} (Phase O). */
    Optional<Lead> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Phase Q: every lead linked to one Customer 360 profile -- see {@code Customer360Service}. */
    List<Lead> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(UUID organizationId, UUID customerId);
}
