package com.aiagent.platform.appointment;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Provider-agnostic orchestration: {@code CheckAvailabilityTool}/{@code BookAppointmentTool}
 * depend only on this class and {@link BookingProvider} (resolved per-call by {@link
 * BookingProviderResolver}), never on a concrete provider directly (see {@link BookingProvider}'s
 * Javadoc). Owns the business-rule validation that must hold true regardless of which provider
 * eventually performs the booking (past-time rejection, business-hours/working-day enforcement,
 * timezone validation) -- a future/external-calendar provider still goes through these same
 * checks before ever being asked to create an event, so the model can never bypass business hours
 * by virtue of which provider happens to be configured. Actual overlap prevention is
 * provider-specific (see {@link InternalBookingProvider}/{@code GoogleCalendarBookingProvider})
 * and is not duplicated here.
 *
 * <p>The provider is resolved fresh on every call (never cached/pinned across a request), which
 * also naturally satisfies the Human Approval flow's revalidation requirement: {@code
 * ApprovalService.reviseAndExecute} re-invokes this same code path on approval, so a calendar
 * connection that was disconnected (or an availability slot that became stale) while a request
 * sat pending is re-checked for real, not assumed still true from when the approval was created.
 */
@Service
public class AppointmentService {

    private final BookingProviderResolver bookingProviderResolver;

    public AppointmentService(BookingProviderResolver bookingProviderResolver) {
        this.bookingProviderResolver = bookingProviderResolver;
    }

    /** Returns an empty list (never an error) for a non-working day, a date with no remaining slots, or a degraded provider -- "no availability" is a normal, expected outcome from the caller's perspective, not a failure. */
    public List<TimeSlot> checkAvailability(UUID organizationId, UUID agentId, LocalDate date, AppointmentConfig config) {
        ZoneId zone = resolveZone(config.timezone());
        LocalDate today = ZonedDateTime.now(zone).toLocalDate();
        if (date.isBefore(today)) {
            return List.of();
        }
        BookingProviderResolution resolution = bookingProviderResolver.resolve(organizationId);
        if (resolution.status() == CalendarConnectionStatus.ERROR) {
            return List.of();
        }
        return resolution.provider().findAvailableSlots(organizationId, agentId, date, config);
    }

    public BookingResult bookAppointment(
            UUID organizationId,
            UUID agentId,
            UUID conversationId,
            String customerName,
            String customerEmail,
            String customerPhone,
            Instant startTime,
            String requestedTimezone,
            AppointmentConfig config) {
        if (customerName == null || customerName.isBlank()) {
            return BookingResult.failure("A booking requires a customer name");
        }
        if (startTime == null) {
            return BookingResult.failure("A booking requires a start time");
        }

        ZoneId zone = resolveZone(requestedTimezone != null && !requestedTimezone.isBlank() ? requestedTimezone : config.timezone());
        if (startTime.isBefore(Instant.now())) {
            return BookingResult.failure("The requested time is in the past");
        }

        ZonedDateTime requested = startTime.atZone(zone);
        if (!config.workingDays().contains(requested.getDayOfWeek())) {
            return BookingResult.failure("The requested day is outside business days");
        }

        Instant endTime = startTime.plusSeconds(config.slotDurationMinutes() * 60L);
        ZonedDateTime requestedEnd = endTime.atZone(zone);
        // Compared as full timestamps (not raw hour-of-day) so a slot crossing midnight is
        // correctly rejected rather than wrapping back into what looks like an early morning hour.
        ZonedDateTime businessStart = requested.toLocalDate().atStartOfDay(zone).plusHours(config.businessStartHour());
        ZonedDateTime businessEnd = requested.toLocalDate().atStartOfDay(zone).plusHours(config.businessEndHour());
        boolean withinHours = !requested.isBefore(businessStart) && !requestedEnd.isAfter(businessEnd);
        if (!withinHours) {
            return BookingResult.failure("The requested time is outside business hours");
        }

        BookingProviderResolution resolution = bookingProviderResolver.resolve(organizationId);
        if (resolution.status() == CalendarConnectionStatus.ERROR) {
            return BookingResult.failure(
                    "Your calendar integration needs attention. Please reconnect Google Calendar and try again.");
        }

        BookingRequest request = new BookingRequest(
                organizationId, agentId, conversationId, customerName, customerEmail, customerPhone, startTime, endTime, zone.getId());
        return resolution.provider().book(request, config);
    }

    private ZoneId resolveZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            return ZoneId.of("UTC");
        }
    }
}
