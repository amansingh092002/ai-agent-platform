package com.aiagent.platform.llm.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Full replacement of the quota configuration (not a sparse/partial patch), matching {@code
 * UpdateAgentRequest}'s convention. {@code dailyRequestLimit} stays nullable -- a daily cap is
 * optional even when the quota itself is configured, mirroring {@code OrganizationLlmQuota}.
 */
public record UpdateQuotaRequest(
        @NotNull Boolean enabled,
        @NotNull @Min(0) Long monthlyTokenLimit,
        @NotNull @Min(0) Integer monthlyRequestLimit,
        @Min(0) Integer dailyRequestLimit) {
}
