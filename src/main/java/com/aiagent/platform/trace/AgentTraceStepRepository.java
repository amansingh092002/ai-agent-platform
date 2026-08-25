package com.aiagent.platform.trace;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentTraceStepRepository extends JpaRepository<AgentTraceStep, UUID> {

    /** Never called directly from a controller with a client-supplied traceId -- callers must first resolve the parent {@link AgentTrace} via an organizationId-scoped lookup (see {@code TraceService}). */
    List<AgentTraceStep> findByTraceIdOrderBySequenceNumberAsc(UUID traceId);

    int countByTraceId(UUID traceId);
}
