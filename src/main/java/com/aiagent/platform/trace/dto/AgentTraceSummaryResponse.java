package com.aiagent.platform.trace.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record AgentTraceSummaryResponse(
        UUID id,
        UUID agentId,
        UUID conversationId,
        String channel,
        String executionType,
        String status,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        Long durationMs,
        Integer totalTokens,
        BigDecimal estimatedCostUsd,
        boolean costEstimated,
        String errorCode) {
}
