package com.aiagent.platform.evaluation.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record EvaluationDatasetResponse(UUID id, UUID agentId, String name, String description, LocalDateTime createdAt) {
}
