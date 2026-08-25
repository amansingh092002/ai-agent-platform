package com.aiagent.platform.trace.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record AgentTraceDetailResponse(
        UUID id,
        UUID agentId,
        UUID conversationId,
        String channel,
        String executionType,
        String status,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        Long durationMs,
        String requestId,
        Integer totalInputTokens,
        Integer totalOutputTokens,
        Integer totalTokens,
        BigDecimal estimatedCostUsd,
        boolean costEstimated,
        String errorCode,
        String errorMessageSafe,
        List<AgentTraceStepResponse> steps) {
}
