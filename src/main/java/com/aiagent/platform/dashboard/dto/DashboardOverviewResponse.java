package com.aiagent.platform.dashboard.dto;

import com.aiagent.platform.organization.dto.OrganizationResponse;

/**
 * {@code monthlyTokenLimit}/{@code monthlyRequestLimit} are {@code null} when the organization
 * has no {@code OrganizationLlmQuota} row configured yet -- distinct from a configured-but-zero
 * limit, and consistent with {@code LlmUsageGuard} treating "no quota row" as its own fail-closed
 * state rather than "unlimited".
 */
public record DashboardOverviewResponse(
        OrganizationResponse organization,
        String currentUserRole,
        long totalAgents,
        long activeAgents,
        long totalConversations,
        long currentMonthTokenUsage,
        long currentMonthRequestUsage,
        Long monthlyTokenLimit,
        Integer monthlyRequestLimit) {
}
