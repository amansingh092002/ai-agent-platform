package com.aiagent.platform.billing;

import com.aiagent.platform.router.ModelTier;
import java.util.Set;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * One plan's complete set of usage/feature/capability limits -- the single place these numbers
 * live (see {@code BillingPlansProperties}, which binds one of these per {@link BillingPlan} from
 * {@code application.yaml}'s {@code app.billing.plans.*}). Nothing else in this application
 * hardcodes a plan's limit; every enforcement point (({@code PlanLimitService}, {@code
 * BillingService#applyPlanLimits}) reads through here.
 *
 * <p>{@code monthlyInputTokenLimit}/{@code monthlyOutputTokenLimit} are informational/display
 * values (shown separately in {@code BillingUsageResponse}, since {@code LlmUsageRecord} already
 * tracks input/output tokens separately) -- the actual hard-stop enforcement uses their sum,
 * written into the existing {@code OrganizationLlmQuota.monthlyTokenLimit} column (see {@code
 * BillingService#applyPlanLimits}'s Javadoc for why: output token cost is only known after the
 * provider responds, so independently enforcing an input-only or output-only cap ahead of the
 * call is not meaningfully possible, and this codebase already accepts that same limitation for
 * its one existing combined token limit).
 */
public record PlanLimits(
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
        boolean widgetEnabled,
        boolean whatsappEnabled,
        boolean voiceEnabled,
        long maxVoiceMinutesPerMonth,
        /** Phase P: gates {@code InstagramConnectionService#connect} -- defaults to {@code false} when a plan config omits it (a deliberately conservative default, matching every other boolean capability flag here). */
        @DefaultValue("false") boolean instagramEnabled,
        /** Phase Q: gates creating/enabling a {@code CustomerJourney} -- defaults to {@code false}, matching every other boolean capability flag here. */
        @DefaultValue("false") boolean journeyAutomationEnabled,
        /** Phase N: which {@link ModelTier}s an agent on this plan's {@code AUTO} model routing may select -- see {@code ModelRoutingPolicy}'s Javadoc. Defaults to FAST-only when a plan config omits it entirely, a deliberately conservative default (never silently grants PREMIUM access) -- see {@code BillingPlansProperties}. Has no effect on {@code FIXED}-mode agents, which are never gated by plan tier. */
        @DefaultValue("FAST") Set<ModelTier> allowedModelTiers) {

    public long monthlyTokenLimit() {
        return monthlyInputTokenLimit + monthlyOutputTokenLimit;
    }

    public boolean isCapabilityEnabled(BillingCapability capability) {
        return switch (capability) {
            case CALENDAR -> calendarEnabled;
            case CRM -> crmEnabled;
            case EMAIL -> emailEnabled;
            case MEMORY -> memoryEnabled;
            case WIDGET -> widgetEnabled;
            case WHATSAPP -> whatsappEnabled;
            case VOICE -> voiceEnabled;
            case INSTAGRAM -> instagramEnabled;
            case JOURNEY_AUTOMATION -> journeyAutomationEnabled;
        };
    }
}
