package com.aiagent.platform.appointment;

/**
 * Which concrete {@link BookingProvider} actually fulfilled (or would fulfill) an appointment.
 * Persisted on {@link Appointment#getProvider()} so a booking honestly records how it was really
 * created, and used by {@link BookingProviderResolver} to select a provider bean by type -- the
 * same "type-tagged bean list" pattern {@code LlmProvider}/{@code LlmUsageGuard} already use.
 */
public enum BookingProviderType {
    INTERNAL,
    GOOGLE
}
