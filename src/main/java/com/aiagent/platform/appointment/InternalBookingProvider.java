package com.aiagent.platform.appointment;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The always-available {@link BookingProvider} implementation: appointments are stored and
 * checked entirely in this application's own database, real slots are computed from real
 * existing bookings, and nothing is ever reported as booked unless a row was actually, durably
 * persisted. No external calendar is contacted. Used for every organization that has not
 * connected (or has disconnected) Google Calendar -- see {@code BookingProviderResolver} -- and
 * remains fully functional with zero external configuration, so local development and any
 * environment without Google Calendar credentials configured are never blocked from booking.
 *
 * <p>Overlap prevention has two independent layers, matching this codebase's established
 * "real DB constraint backs an application-level check" convention: {@link
 * AppointmentRepository#existsOverlapping} is a fast pre-check for a clear error message, and
 * {@code excl_appointments_no_overlap} (a Postgres {@code EXCLUDE USING gist} constraint, see the
 * migration) is the actual race-free guard -- a concurrent double-booking attempt that slips past
 * the pre-check still fails at insert time and is translated to a safe {@link BookingResult}
 * failure, never a duplicate booking.
 */
@Component
public class InternalBookingProvider implements BookingProvider {

    private static final Logger log = LoggerFactory.getLogger(InternalBookingProvider.class);

    private final AppointmentRepository appointmentRepository;

    public InternalBookingProvider(AppointmentRepository appointmentRepository) {
        this.appointmentRepository = appointmentRepository;
    }

    @Override
    public BookingProviderType getProviderType() {
        return BookingProviderType.INTERNAL;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TimeSlot> findAvailableSlots(UUID organizationId, UUID agentId, LocalDate date, AppointmentConfig config) {
        ZoneId zone = ZoneId.of(config.timezone());
        if (!config.workingDays().contains(date.getDayOfWeek())) {
            return List.of();
        }

        ZonedDateTime dayStart = ZonedDateTime.of(date, LocalTime.of(config.businessStartHour(), 0), zone);
        ZonedDateTime dayEnd = ZonedDateTime.of(date, LocalTime.of(config.businessEndHour(), 0), zone);
        Instant now = Instant.now();

        List<TimeSlot> slots = new ArrayList<>();
        ZonedDateTime cursor = dayStart;
        while (!cursor.plusMinutes(config.slotDurationMinutes()).isAfter(dayEnd)) {
            Instant slotStart = cursor.toInstant();
            Instant slotEnd = cursor.plusMinutes(config.slotDurationMinutes()).toInstant();
            if (slotStart.isAfter(now) && !appointmentRepository.existsOverlapping(agentId, slotStart, slotEnd)) {
                slots.add(new TimeSlot(slotStart, slotEnd));
            }
            cursor = cursor.plusMinutes(config.slotDurationMinutes());
        }
        return slots;
    }

    @Override
    @Transactional
    public BookingResult book(BookingRequest request, AppointmentConfig config) {
        if (appointmentRepository.existsOverlapping(request.agentId(), request.startTime(), request.endTime())) {
            return BookingResult.failure("This time slot is no longer available. Please choose another.");
        }

        Appointment appointment = new Appointment();
        appointment.setOrganizationId(request.organizationId());
        appointment.setAgentId(request.agentId());
        appointment.setConversationId(request.conversationId());
        appointment.setCustomerId(request.customerId());
        appointment.setCustomerName(request.customerName());
        appointment.setCustomerEmail(request.customerEmail());
        appointment.setCustomerPhone(request.customerPhone());
        appointment.setStartTime(request.startTime());
        appointment.setEndTime(request.endTime());
        appointment.setTimezone(request.timezone());
        appointment.setStatus(AppointmentStatus.BOOKED);

        try {
            Appointment saved = appointmentRepository.save(appointment);
            return BookingResult.success(saved.getId(), saved.getStartTime(), saved.getEndTime());
        } catch (DataIntegrityViolationException ex) {
            log.info("Booking raced a concurrent overlapping booking agentId={}", request.agentId());
            return BookingResult.failure("This time slot was just booked by someone else. Please choose another.");
        }
    }
}
