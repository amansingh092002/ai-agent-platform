package com.aiagent.platform.llm.dto;

import java.util.UUID;

/**
 * {@code configured} is {@code false} when the organization has no {@code OrganizationLlmQuota}
 * row yet -- {@code LlmUsageGuard} fails closed in that state (every LLM request is rejected),
 * so the dashboard must be able to tell "not configured" apart from "configured with a zero
 * limit". The remaining fields are {@code null} in that case.
 */
public record QuotaResponse(
        UUID organizationId,
        boolean configured,
        boolean enabled,
        Long monthlyTokenLimit,
        Integer monthlyRequestLimit,
        Integer dailyRequestLimit) {
}
