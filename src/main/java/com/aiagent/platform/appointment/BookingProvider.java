package com.aiagent.platform.appointment;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Abstraction over "where appointment availability/booking actually happens" -- {@code
 * AppointmentService} depends only on this interface (via {@code BookingProviderResolver}), never
 * on a concrete implementation directly, so a provider can be added by implementing this
 * interface without any change to {@code AppointmentService}, {@code CheckAvailabilityTool}, or
 * {@code BookAppointmentTool}. Two implementations exist: {@link InternalBookingProvider} (always
 * available, no external dependency) and {@code GoogleCalendarBookingProvider} (used only when an
 * organization has an ACTIVE Google Calendar connection -- see {@code BookingProviderResolver}).
 */
public interface BookingProvider {

    BookingProviderType getProviderType();

    List<TimeSlot> findAvailableSlots(UUID organizationId, UUID agentId, LocalDate date, AppointmentConfig config);

    /** Must never report {@link BookingResult#success} unless a booking was actually, durably created. */
    BookingResult book(BookingRequest request, AppointmentConfig config);
}
