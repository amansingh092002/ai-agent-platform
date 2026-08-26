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

    /** Phase O's "average response latency" core metric -- reuses the EXISTING {@code durationMs} every trace already records, never a second timing system. {@code null} (not zero) when no completed trace exists in range -- see {@code OutcomeAnalyticsService}'s "never divide by zero / never fabricate" rule. */
    @Query("select avg(t.durationMs) from AgentTrace t where t.organizationId = :organizationId "
            + "and (:agentId is null or t.agentId = :agentId) "
            + "and (:channel is null or t.channel = :channel) "
            + "and t.durationMs is not null "
            + "and (cast(:from as timestamp) is null or t.startedAt >= :from) "
            + "and (cast(:to as timestamp) is null or t.startedAt <= :to)")
    Double averageDurationMs(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("channel") com.aiagent.platform.conversation.ConversationChannel channel,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
