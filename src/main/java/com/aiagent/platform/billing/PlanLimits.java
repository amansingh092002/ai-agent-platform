package com.aiagent.platform.billing;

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
        long maxVoiceMinutesPerMonth) {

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
        };
    }
}
