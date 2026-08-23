package com.aiagent.platform.llm.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Deliberately mirrors {@code LlmUsageRecord} exactly -- that entity never stores conversation content, only counts and identifiers, so there is nothing to redact here. */
public record UsageRecordResponse(
        UUID id,
        UUID agentId,
        String provider,
        String model,
        Integer inputTokens,
        Integer outputTokens,
        Integer totalTokens,
        String status,
        LocalDateTime createdAt) {
}
