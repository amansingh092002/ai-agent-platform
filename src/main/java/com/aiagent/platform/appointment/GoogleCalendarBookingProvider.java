package com.aiagent.platform.appointment;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.CalendarProvider;
import com.aiagent.platform.calendar.CalendarReauthRequiredException;
import com.aiagent.platform.calendar.GoogleBusyInterval;
import com.aiagent.platform.calendar.GoogleCalendarApiClient;
import com.aiagent.platform.calendar.GoogleCalendarEventRequest;
import com.aiagent.platform.calendar.GoogleCalendarIntegrationException;
import com.aiagent.platform.calendar.GoogleEventCreationResult;
import com.aiagent.platform.calendar.GoogleTokenRefreshService;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;
import com.aiagent.platform.calendar.OrganizationCalendarConnectionRepository;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The Google Calendar {@link BookingProvider} implementation -- used only when {@code
 * BookingProviderResolver} determines an organization has an ACTIVE Google connection with a
 * selected calendar; every other case still goes through {@link InternalBookingProvider}. All
 * Google-specific mechanics (OAuth token handling, the raw Calendar API shape, provider error
 * mapping) live behind {@link GoogleCalendarApiClient}/{@link GoogleTokenRefreshService} -- this
 * class, like {@link InternalBookingProvider}, only ever speaks {@code TimeSlot}/{@code
 * BookingRequest}/{@code BookingResult} to its caller ({@link AppointmentService}), which remains
 * completely provider-agnostic.
 *
 * <p><strong>Double-booking:</strong> Google's {@code events.insert} has no atomic
 * "insert-only-if-free" semantics, unlike {@code InternalBookingProvider}'s real Postgres {@code
 * EXCLUDE} constraint -- so {@link #book} (a) takes a per-organization {@link CalendarBookingLock}
 * spanning the entire recheck-then-insert sequence (serializing concurrent attempts made through
 * this application), and (b) unconditionally re-queries free/busy for the exact requested slot
 * immediately before inserting the event, regardless of whether the caller already called {@link
 * #findAvailableSlots} moments earlier -- stale availability is never trusted. Neither mechanism
 * can prevent a race against someone booking the same slot directly in Google Calendar's own UI;
 * that is an inherent limit of Google not exposing an atomic booking primitive, not a gap in this
 * implementation (see {@link CalendarBookingLock}'s Javadoc).
 */
@Component
public class GoogleCalendarBookingProvider implements BookingProvider {

    private static final Logger log = LoggerFactory.getLogger(GoogleCalendarBookingProvider.class);
    private static final String EVENT_TITLE_TEMPLATE = "Appointment: %s";

    private final OrganizationCalendarConnectionRepository connectionRepository;
    private final GoogleTokenRefreshService tokenRefreshService;
    private final GoogleCalendarApiClient apiClient;
    private final CalendarBookingLock bookingLock;
    private final AppointmentRepository appointmentRepository;

    public GoogleCalendarBookingProvider(
            OrganizationCalendarConnectionRepository connectionRepository,
            GoogleTokenRefreshService tokenRefreshService,
            GoogleCalendarApiClient apiClient,
            CalendarBookingLock bookingLock,
            AppointmentRepository appointmentRepository) {
        this.connectionRepository = connectionRepository;
        this.tokenRefreshService = tokenRefreshService;
        this.apiClient = apiClient;
        this.bookingLock = bookingLock;
        this.appointmentRepository = appointmentRepository;
    }

    @Override
    public BookingProviderType getProviderType() {
        return BookingProviderType.GOOGLE;
    }

    @Override
    public List<TimeSlot> findAvailableSlots(UUID organizationId, UUID agentId, LocalDate date, AppointmentConfig config) {
        OrganizationCalendarConnection connection = requireUsableConnection(organizationId);
        ZoneId zone = ZoneId.of(config.timezone());
        if (!config.workingDays().contains(date.getDayOfWeek())) {
            return List.of();
        }

        ZonedDateTime dayStart = ZonedDateTime.of(date, LocalTime.of(config.businessStartHour(), 0), zone);
        ZonedDateTime dayEnd = ZonedDateTime.of(date, LocalTime.of(config.businessEndHour(), 0), zone);

        List<GoogleBusyInterval> busy;
        try {
            String accessToken = tokenRefreshService.getValidAccessToken(connection.getId());
            busy = apiClient.queryFreeBusy(accessToken, connection.getSelectedCalendarId(), dayStart.toInstant(), dayEnd.toInstant());
        } catch (GoogleCalendarIntegrationException | CalendarReauthRequiredException ex) {
            log.warn("Google free/busy lookup failed organizationId={} agentId={}", organizationId, agentId, ex);
            return List.of();
        }

        Instant now = Instant.now();
        List<TimeSlot> slots = new ArrayList<>();
        ZonedDateTime cursor = dayStart;
        while (!cursor.plusMinutes(config.slotDurationMinutes()).isAfter(dayEnd)) {
            Instant slotStart = cursor.toInstant();
            Instant slotEnd = cursor.plusMinutes(config.slotDurationMinutes()).toInstant();
            if (slotStart.isAfter(now) && !overlapsAny(slotStart, slotEnd, busy)) {
                slots.add(new TimeSlot(slotStart, slotEnd));
            }
            cursor = cursor.plusMinutes(config.slotDurationMinutes());
        }
        return slots;
    }

    @Override
    public BookingResult book(BookingRequest request, AppointmentConfig config) {
        OrganizationCalendarConnection connection = requireUsableConnection(request.organizationId());
        return bookingLock.withLock(request.organizationId(), () -> doBook(connection, request));
    }

    private BookingResult doBook(OrganizationCalendarConnection connection, BookingRequest request) {
        String accessToken;
        try {
            accessToken = tokenRefreshService.getValidAccessToken(connection.getId());
        } catch (CalendarReauthRequiredException ex) {
            return BookingResult.failure("Your calendar integration needs attention. Please reconnect Google Calendar.");
        }

        // Mandatory recheck immediately before booking -- never trust availability computed
        // moments earlier by findAvailableSlots (see class Javadoc).
        List<GoogleBusyInterval> busy;
        try {
            busy = apiClient.queryFreeBusy(accessToken, connection.getSelectedCalendarId(), request.startTime(), request.endTime());
        } catch (GoogleCalendarIntegrationException ex) {
            return BookingResult.failure("Could not confirm calendar availability. Please try again.");
        }
        if (overlapsAny(request.startTime(), request.endTime(), busy)) {
            return BookingResult.failure("This time slot was just booked by someone else. Please choose another.");
        }

        GoogleCalendarEventRequest eventRequest = new GoogleCalendarEventRequest(
                EVENT_TITLE_TEMPLATE.formatted(request.customerName()),
                null,
                request.startTime(),
                request.endTime(),
                request.timezone(),
                request.customerEmail());

        GoogleEventCreationResult event;
        try {
            event = apiClient.insertEvent(accessToken, connection.getSelectedCalendarId(), eventRequest);
        } catch (GoogleCalendarIntegrationException ex) {
            log.warn("Google Calendar event creation failed organizationId={} agentId={}", request.organizationId(), request.agentId(), ex);
            return BookingResult.failure("Booking the appointment failed. Please try again.");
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
        appointment.setProvider(BookingProviderType.GOOGLE);
        appointment.setExternalEventId(event.eventId());
        appointment.setExternalCalendarId(connection.getSelectedCalendarId());
        appointment.setExternalBookingStatus(event.status());
        Appointment saved = appointmentRepository.save(appointment);

        return BookingResult.success(saved.getId(), saved.getStartTime(), saved.getEndTime());
    }

    private boolean overlapsAny(Instant start, Instant end, List<GoogleBusyInterval> busy) {
        return busy.stream().anyMatch(interval -> start.isBefore(interval.end()) && end.isAfter(interval.start()));
    }

    private OrganizationCalendarConnection requireUsableConnection(UUID organizationId) {
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)
                .orElseThrow(() -> new IllegalStateException("GoogleCalendarBookingProvider invoked without a connection -- BookingProviderResolver should never do this"));
        if (connection.getStatus() != CalendarConnectionStatus.CONNECTED || connection.getSelectedCalendarId() == null) {
            throw new IllegalStateException("GoogleCalendarBookingProvider invoked without an active, calendar-selected connection");
        }
        return connection;
    }
}
