package com.aiagent.platform.billing.dto;

import com.aiagent.platform.billing.BillingPlan;

/** One row of the plan comparison table -- lets the dashboard render every plan's real, backend-configured limits (see {@code PlanLimits}) rather than hardcoding commercial numbers in the frontend. Static configuration, not organization-specific data. */
public record PlanCatalogEntryResponse(
        BillingPlan plan,
        int monthlyRequestLimit,
        long monthlyInputTokenLimit,
        long monthlyOutputTokenLimit,
        int maxAgents,
        int maxKnowledgeBases,
        int maxDocuments,
        int maxTeamMembers,
        boolean calendarEnabled,
        boolean crmEnabled,
        boolean emailEnabled,
        boolean memoryEnabled,
        boolean widgetEnabled) {
}
