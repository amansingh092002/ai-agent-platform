package com.aiagent.platform.analytics;

/**
 * A provider/channel/industry-neutral catalog of trusted business-domain transitions worth
 * tracking (see the phase's own "one outcome framework, not RealEstateAnalytics/
 * HealthcareAnalytics/SalonAnalytics" architecture principle). Deliberately does NOT include
 * every outcome type the phase's spec lists as "possible" -- {@code CONVERSATION_RESOLVED},
 * {@code FOLLOW_UP_SCHEDULED}, {@code FEEDBACK_COLLECTED}, and {@code CUSTOMER_OPT_OUT} were
 * evaluated and left out because this codebase has no existing trusted domain transition that
 * would back them honestly yet (see the phase's own "a trusted domain transition must happen"
 * rule and README's "Known V1 limitations" section) -- adding them would mean either fabricating
 * a signal or silently repurposing an unrelated one.
 */
public enum OutcomeType {
    LEAD_CREATED,
    LEAD_QUALIFIED,
    APPOINTMENT_BOOKED,
    APPOINTMENT_COMPLETED,
    APPOINTMENT_CANCELED,
    HUMAN_HANDOFF,
    CALL_COMPLETED,
    CRM_SYNCED,
    EMAIL_SENT
}
