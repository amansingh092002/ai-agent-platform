package com.aiagent.platform.journey;

/** Trusted business events a journey may start from -- see the phase's own explicit "do not trigger based solely on LLM text" requirement. Each value corresponds to an existing, already-authoritative domain transition ({@code LeadService}/{@code AppointmentService}/{@code OutcomeEventService}), never raw model output. */
public enum JourneyTriggerType {
    LEAD_CREATED,
    LEAD_QUALIFIED,
    APPOINTMENT_BOOKED,
    APPOINTMENT_COMPLETED,
    CONVERSATION_STARTED,
    OUTCOME_EVENT
}
