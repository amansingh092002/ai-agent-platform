package com.aiagent.platform.journey;

/** A safe, optional business-stage label for a {@link JourneyExecution} -- see section 14: not every journey needs to use every value, and {@code UPDATE_STAGE} steps are the only thing that changes it. */
public enum CustomerJourneyStage {
    NEW,
    CONTACTED,
    QUALIFYING,
    INTERESTED,
    FOLLOW_UP,
    APPOINTMENT_PENDING,
    APPOINTMENT_BOOKED,
    APPOINTMENT_COMPLETED,
    CONVERTED,
    LOST,
    OPTED_OUT
}
