package com.aiagent.platform.billing;

/**
 * The controlled, closed set of plan-gated capabilities -- checked centrally by {@code
 * PlanLimitService#requireCapability}, never scattered as {@code if (plan == PRO)} through
 * application code (see that class's Javadoc for exactly which existing call sites each of these
 * gates). Deliberately does NOT include a generic catch-all "advanced tools" flag: every tool
 * category that is actually plan-gated already has its own specific capability below, and an
 * un-gated tool category (knowledge search, lead capture, internal appointment booking) is
 * available on every plan, including {@link BillingPlan#FREE} -- see {@code
 * PlanLimitService}'s Javadoc for the full reasoning.
 */
public enum BillingCapability {
    /** Connecting an external Google Calendar. Internal (database-backed) appointment scheduling is always available on every plan, gated by nothing here. */
    CALENDAR,
    /** Connecting HubSpot. */
    CRM,
    /** Enabling a {@code COMMUNICATION}-category tool (currently {@code send_email}) on an agent. */
    EMAIL,
    /** Enabling a {@code MEMORY}-category tool ({@code save_memory}/{@code forget_memory}) on an agent. */
    MEMORY,
    /** Enabling the embeddable chat widget for an agent. */
    WIDGET,
    /** Connecting a WhatsApp Business number (see {@code WhatsAppConnectionService#connect}). */
    WHATSAPP,
    /** Enabling the Voice channel (see {@code VoiceConnectionService#connect}) -- monthly voice-minute limits are enforced separately, see {@code PlanLimits#maxVoiceMinutesPerMonth}. */
    VOICE,
    /** Connecting an Instagram professional account (see {@code InstagramConnectionService#connect}). Gated consistently with WhatsApp -- no separate Instagram quota. */
    INSTAGRAM,
    /** Phase Q: creating/enabling a {@code CustomerJourney} at all -- separate from, and checked BEFORE, any per-channel capability a journey's steps might use (see {@code ChannelEntitlementResolver}'s Javadoc: a WhatsApp-only organization can run journeys that never touch Voice, but an organization with no journey automation at all cannot create one regardless of which channels it has). */
    JOURNEY_AUTOMATION
}
