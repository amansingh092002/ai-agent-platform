package com.aiagent.platform.evaluation.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record EvaluationResultResponse(
        UUID id,
        UUID runId,
        UUID caseId,
        UUID traceId,
        UUID journeyExecutionId,
        String status,
        BigDecimal score,
        Long latencyMs,
        Integer totalTokens,
        BigDecimal estimatedCostUsd,
        String failureReason) {
}
