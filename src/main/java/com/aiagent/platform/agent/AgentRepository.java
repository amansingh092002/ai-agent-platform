package com.aiagent.platform.agent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentRepository extends JpaRepository<Agent, UUID> {

    /** Prefer this over plain {@code findById} + an assumed org check: scoping is enforced by the query itself. */
    Optional<Agent> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<Agent> findByOrganizationId(UUID organizationId);

    List<Agent> findByOrganizationIdAndStatus(UUID organizationId, AgentStatus status);

    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);

    /** DB-side counts for dashboard summaries -- never loads the underlying rows. */
    long countByOrganizationId(UUID organizationId);

    long countByOrganizationIdAndStatus(UUID organizationId, AgentStatus status);
}
