package com.aiagent.platform.billing.dto;

import java.time.Instant;

/**
 * {@code includedRequestLimit} reflects the organization's actual, currently-enforced {@code
 * OrganizationLlmQuota} row (which {@code BillingService#applyPlanLimits} keeps in sync with the
 * plan, but which an organization admin may still additionally tighten via the pre-existing
 * quota API) -- always the real number {@code LlmUsageGuard} is enforcing, never a number
 * computed independently of it. The input/output token figures are display-only breakdowns (see
 * {@code PlanLimits}'s Javadoc for why); the actual hard stop is the combined total the request
 * fields above already reflect via {@code OrganizationLlmQuota.monthlyTokenLimit}.
 */
public record BillingUsageResponse(
        Instant periodStart,
        long includedRequestLimit,
        long usedRequests,
        long remainingRequests,
        long includedInputTokenLimit,
        long usedInputTokens,
        long remainingInputTokens,
        long includedOutputTokenLimit,
        long usedOutputTokens,
        long remainingOutputTokens) {
}
