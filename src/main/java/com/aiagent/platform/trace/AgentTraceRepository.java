package com.aiagent.platform.trace;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentTraceRepository extends JpaRepository<AgentTrace, UUID> {

    /** Scoped by organizationId too, not just id -- a cross-tenant traceId must be indistinguishable from a nonexistent one; see the class Javadoc's tenant-isolation rule. */
    Optional<AgentTrace> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<AgentTrace> findByOrganizationIdOrderByStartedAtDesc(UUID organizationId, Pageable pageable);

    List<AgentTrace> findByOrganizationIdAndAgentIdOrderByStartedAtDesc(UUID organizationId, UUID agentId, Pageable pageable);

    List<AgentTrace> findByOrganizationIdAndConversationIdOrderByStartedAtDesc(UUID organizationId, UUID conversationId);

    @Modifying
    @Query("delete from AgentTrace t where t.createdAt < :cutoff")
    int deleteByCreatedAtBefore(@Param("cutoff") LocalDateTime cutoff);
}
