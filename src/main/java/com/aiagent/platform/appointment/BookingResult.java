package com.aiagent.platform.appointment;

import java.time.Instant;
import java.util.UUID;

/** Explicit success/failure status -- a {@link BookingProvider} must never claim a booking succeeded when it did not. */
public record BookingResult(boolean success, String errorMessage, UUID appointmentId, Instant startTime, Instant endTime) {

    public static BookingResult success(UUID appointmentId, Instant startTime, Instant endTime) {
        return new BookingResult(true, null, appointmentId, startTime, endTime);
    }

    public static BookingResult failure(String errorMessage) {
        return new BookingResult(false, errorMessage, null, null, null);
    }
}
