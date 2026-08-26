package com.aiagent.platform.trace.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record AgentTraceStepResponse(
        UUID id,
        String stepType,
        String name,
        boolean success,
        LocalDateTime startedAt,
        Long durationMs,
        String inputSummary,
        String outputSummary,
        Integer inputTokens,
        Integer outputTokens,
        String model,
        String provider,
        String errorMessage,
        Integer sequenceNumber,
        String modelTier,
        String routeReason) {
}
