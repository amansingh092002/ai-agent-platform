package com.aiagent.platform.trace;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.trace.dto.AgentTraceDetailResponse;
import com.aiagent.platform.trace.dto.AgentTraceStepResponse;
import com.aiagent.platform.trace.dto.AgentTraceSummaryResponse;
import com.aiagent.platform.trace.dto.TraceReplayResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated, permission-protected -- same convention as every other
 * dashboard controller in this codebase (resolve caller from {@link AuthenticatedUser}, let
 * {@link TraceService} own every authorization/tenant-scoping decision).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/traces")
public class TraceController {

    private final TraceService traceService;

    public TraceController(TraceService traceService) {
        this.traceService = traceService;
    }

    @GetMapping
    public ResponseEntity<List<AgentTraceSummaryResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(defaultValue = "50") int limit) {
        List<AgentTraceSummaryResponse> response = traceService.listTraces(organizationId, principal.getNumericId(), agentId, limit).stream()
                .map(this::toSummary)
                .toList();
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{traceId}")
    public ResponseEntity<AgentTraceDetailResponse> get(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID traceId) {
        AgentTrace trace = traceService.getTrace(organizationId, traceId, principal.getNumericId());
        List<AgentTraceStepResponse> steps =
                traceService.getSteps(organizationId, traceId, principal.getNumericId()).stream().map(this::toStep).toList();
        return ResponseEntity.ok(toDetail(trace, steps));
    }

    @PostMapping("/{traceId}/replay")
    public ResponseEntity<TraceReplayResponse> replay(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID traceId) {
        UUID newTraceId = traceService.replay(organizationId, traceId, principal.getNumericId());
        return ResponseEntity.ok(new TraceReplayResponse(newTraceId));
    }

    private AgentTraceSummaryResponse toSummary(AgentTrace trace) {
        return new AgentTraceSummaryResponse(
                trace.getId(), trace.getAgentId(), trace.getConversationId(), trace.getChannel().name(), trace.getExecutionType().name(),
                trace.getStatus().name(), trace.getStartedAt(), trace.getCompletedAt(), trace.getDurationMs(), trace.getTotalTokens(),
                trace.getEstimatedCostUsd(), trace.isCostEstimated(), trace.getErrorCode());
    }

    private AgentTraceDetailResponse toDetail(AgentTrace trace, List<AgentTraceStepResponse> steps) {
        return new AgentTraceDetailResponse(
                trace.getId(), trace.getAgentId(), trace.getConversationId(), trace.getChannel().name(), trace.getExecutionType().name(),
                trace.getStatus().name(), trace.getStartedAt(), trace.getCompletedAt(), trace.getDurationMs(), trace.getRequestId(),
                trace.getTotalInputTokens(), trace.getTotalOutputTokens(), trace.getTotalTokens(), trace.getEstimatedCostUsd(),
                trace.isCostEstimated(), trace.getErrorCode(), trace.getErrorMessageSafe(), steps);
    }

    private AgentTraceStepResponse toStep(AgentTraceStep step) {
        return new AgentTraceStepResponse(
                step.getId(), step.getStepType().name(), step.getName(), step.isSuccess(), step.getStartedAt(), step.getDurationMs(),
                step.getInputSummary(), step.getOutputSummary(), step.getInputTokens(), step.getOutputTokens(), step.getModel(),
                step.getProvider(), step.getErrorMessage(), step.getSequenceNumber(), step.getModelTier(), step.getRouteReason());
    }
}
