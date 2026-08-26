package com.aiagent.platform.trace;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentTraceStepRepository extends JpaRepository<AgentTraceStep, UUID> {

    /** Never called directly from a controller with a client-supplied traceId -- callers must first resolve the parent {@link AgentTrace} via an organizationId-scoped lookup (see {@code TraceService}). */
    List<AgentTraceStep> findByTraceIdOrderBySequenceNumberAsc(UUID traceId);

    int countByTraceId(UUID traceId);

    /**
     * Phase O's "where is the AI being limited by policy?" analytics (section 22) -- read
     * directly from the EXISTING {@code GUARDRAIL} trace steps {@code GuardrailEngine} already
     * records, never a second, duplicated outcome-event copy of the same fact (see the phase's
     * own "must not become a second source of truth" rule). {@code AgentTraceStep} has no
     * organizationId of its own, so this joins to its parent {@link AgentTrace} on the plain
     * scalar {@code traceId} -- an explicit ad-hoc ON-clause join between two otherwise-unrelated
     * entities, which Hibernate supports natively.
     */
    @Query("select s.name as reason, s.success as success, count(s) as count from AgentTraceStep s "
            + "join AgentTrace t on t.id = s.traceId "
            + "where t.organizationId = :organizationId and s.stepType = com.aiagent.platform.trace.TraceStepType.GUARDRAIL "
            + "and (:agentId is null or t.agentId = :agentId) "
            + "and (cast(:from as timestamp) is null or t.startedAt >= :from) "
            + "and (cast(:to as timestamp) is null or t.startedAt <= :to) "
            + "group by s.name, s.success")
    List<GuardrailReasonProjection> countGuardrailStepsByReason(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
