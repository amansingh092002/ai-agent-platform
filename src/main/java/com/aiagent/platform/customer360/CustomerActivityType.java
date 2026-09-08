package com.aiagent.platform.customer360;

/**
 * The Customer 360 timeline's source types (section 15's "complete activity timeline"). {@code
 * CALL} (a {@code VoiceSession}) and CRM/approval/channel-change events are a documented V1
 * limitation, NOT included here -- {@code VoiceSession} has no {@code customerId} column and
 * {@code OutcomeEvent} has no direct one either (only a polymorphic join through {@code Lead}/
 * {@code Appointment}'s own {@code customerId}, depending on {@code sourceType}), both judged too
 * complex to add safely within this phase's scope (see the phase report's "remaining
 * limitations" -- never silently fabricated, always honestly scoped).
 */
public enum CustomerActivityType {
    CONVERSATION,
    LEAD,
    APPOINTMENT,
    JOURNEY_EXECUTION
}
