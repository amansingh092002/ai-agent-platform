package com.aiagent.platform.billing.dto;

import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.SubscriptionStatus;
import java.time.Instant;

/**
 * Never carries a Stripe secret key, webhook secret, or raw Stripe customer/subscription id --
 * only the plan/subscription facts a dashboard needs to render, plus this plan's feature limits
 * (from the same {@code PlanLimits} {@code BillingService}/{@code PlanLimitService} both read,
 * so the UI and the enforcement it renders around are always the same numbers).
 */
public record BillingResponse(
        BillingPlan plan,
        SubscriptionStatus subscriptionStatus,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        boolean cancelAtPeriodEnd,
        Instant trialEnd,
        int maxAgents,
        int maxKnowledgeBases,
        int maxDocuments,
        int maxTeamMembers,
        boolean calendarEnabled,
        boolean crmEnabled,
        boolean emailEnabled,
        boolean memoryEnabled,
        boolean widgetEnabled,
        boolean whatsappEnabled,
        boolean instagramEnabled,
        boolean voiceEnabled,
        boolean journeyAutomationEnabled) {
}
