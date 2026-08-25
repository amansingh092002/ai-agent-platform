package com.aiagent.platform.evaluation.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record EvaluationRunResponse(
        UUID id,
        UUID datasetId,
        UUID agentId,
        String status,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        int totalCases,
        int passed,
        int failed,
        int errored) {
}
