package com.aiagent.platform.appointment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.CalendarProvider;
import com.aiagent.platform.calendar.CalendarReauthRequiredException;
import com.aiagent.platform.calendar.GoogleBusyInterval;
import com.aiagent.platform.calendar.GoogleCalendarApiClient;
import com.aiagent.platform.calendar.GoogleCalendarEventRequest;
import com.aiagent.platform.calendar.GoogleEventCreationResult;
import com.aiagent.platform.calendar.GoogleTokenRefreshService;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;
import com.aiagent.platform.calendar.OrganizationCalendarConnectionRepository;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Plain unit test -- no Spring context, no database. Every collaborator is mocked; proves this provider's own decision logic (availability filtering, the mandatory pre-book recheck, safe failure on reauth/conflict, and what gets persisted on success). */
class GoogleCalendarBookingProviderTest {

    private final OrganizationCalendarConnectionRepository connectionRepository = mock(OrganizationCalendarConnectionRepository.class);
    private final GoogleTokenRefreshService tokenRefreshService = mock(GoogleTokenRefreshService.class);
    private final GoogleCalendarApiClient apiClient = mock(GoogleCalendarApiClient.class);
    private final CalendarBookingLock bookingLock = mock(CalendarBookingLock.class);
    private final AppointmentRepository appointmentRepository = mock(AppointmentRepository.class);
    private final GoogleCalendarBookingProvider provider = new GoogleCalendarBookingProvider(
            connectionRepository, tokenRefreshService, apiClient, bookingLock, appointmentRepository);

    private static final AppointmentConfig CONFIG = new AppointmentConfig(
            "UTC", 9, 17, 30, EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY));

    @SuppressWarnings("unchecked")
    private void stubLockToRunInline() {
        when(bookingLock.withLock(any(), any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(1)).get());
    }

    private OrganizationCalendarConnection connectedConnection(UUID organizationId) {
        OrganizationCalendarConnection connection = new OrganizationCalendarConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CalendarProvider.GOOGLE);
        connection.setStatus(CalendarConnectionStatus.CONNECTED);
        connection.setSelectedCalendarId("primary");
        return connection;
    }

    @Test
    void reportsGoogleAsItsProviderType() {
        assertThat(provider.getProviderType()).isEqualTo(BookingProviderType.GOOGLE);
    }

    @Test
    void availableSlotsExcludeAnyTimeGoogleReportsAsBusy() {
        UUID organizationId = UUID.randomUUID();
        OrganizationCalendarConnection connection = connectedConnection(organizationId);
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.of(connection));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("ya29.access");
        LocalDate monday = nextMonday();
        when(apiClient.queryFreeBusy(eq("ya29.access"), eq("primary"), any(), any()))
                .thenReturn(List.of(new GoogleBusyInterval(at(monday, 10), at(monday, 10, 30))));

        List<TimeSlot> slots = provider.findAvailableSlots(organizationId, UUID.randomUUID(), monday, CONFIG);

        assertThat(slots).noneMatch(slot -> slot.start().equals(at(monday, 10)));
        assertThat(slots).anyMatch(slot -> slot.start().equals(at(monday, 9)));
    }

    @Test
    void aFreeBusyLookupFailureDegradesToNoSlotsRatherThanPropagating() {
        UUID organizationId = UUID.randomUUID();
        OrganizationCalendarConnection connection = connectedConnection(organizationId);
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.of(connection));
        when(tokenRefreshService.getValidAccessToken(any())).thenThrow(new CalendarReauthRequiredException());

        List<TimeSlot> slots = provider.findAvailableSlots(organizationId, UUID.randomUUID(), nextMonday(), CONFIG);

        assertThat(slots).isEmpty();
    }

    @Test
    void bookingRechecksFreeBusyImmediatelyBeforeInsertingRegardlessOfEarlierAvailability() {
        UUID organizationId = UUID.randomUUID();
        OrganizationCalendarConnection connection = connectedConnection(organizationId);
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.of(connection));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("ya29.access");
        stubLockToRunInline();
        LocalDate monday = nextMonday();
        Instant start = at(monday, 10);
        Instant end = at(monday, 10, 30);
        // Someone else already booked this exact slot directly on Google's side since availability was last checked.
        when(apiClient.queryFreeBusy("ya29.access", "primary", start, end))
                .thenReturn(List.of(new GoogleBusyInterval(start, end)));

        BookingRequest request = new BookingRequest(organizationId, UUID.randomUUID(), UUID.randomUUID(), null, "Jane Doe", null, null, start, end, "UTC");
        BookingResult result = provider.book(request, CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("just booked");
        verify(apiClient, never()).insertEvent(anyString(), anyString(), any());
        verify(appointmentRepository, never()).save(any());
    }

    @Test
    void aSuccessfulBookingCreatesTheEventAndPersistsAppointmentWithGoogleProviderFields() {
        UUID organizationId = UUID.randomUUID();
        OrganizationCalendarConnection connection = connectedConnection(organizationId);
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.of(connection));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("ya29.access");
        stubLockToRunInline();
        LocalDate monday = nextMonday();
        Instant start = at(monday, 10);
        Instant end = at(monday, 10, 30);
        when(apiClient.queryFreeBusy("ya29.access", "primary", start, end)).thenReturn(List.of());
        when(apiClient.insertEvent(eq("ya29.access"), eq("primary"), any(GoogleCalendarEventRequest.class)))
                .thenReturn(new GoogleEventCreationResult("evt_123", "confirmed"));
        when(appointmentRepository.save(any(Appointment.class))).thenAnswer(inv -> {
            Appointment appointment = inv.getArgument(0);
            ReflectionTestUtils.setField(appointment, "id", UUID.randomUUID());
            return appointment;
        });

        BookingRequest request = new BookingRequest(organizationId, UUID.randomUUID(), UUID.randomUUID(), null, "Jane Doe", "jane@example.com", null, start, end, "UTC");
        BookingResult result = provider.book(request, CONFIG);

        assertThat(result.success()).isTrue();
        org.mockito.ArgumentCaptor<Appointment> captor = org.mockito.ArgumentCaptor.forClass(Appointment.class);
        verify(appointmentRepository).save(captor.capture());
        Appointment saved = captor.getValue();
        assertThat(saved.getProvider()).isEqualTo(BookingProviderType.GOOGLE);
        assertThat(saved.getExternalEventId()).isEqualTo("evt_123");
        assertThat(saved.getExternalCalendarId()).isEqualTo("primary");
        assertThat(saved.getExternalBookingStatus()).isEqualTo("confirmed");
    }

    @Test
    void aReauthRequiredDuringBookingReturnsASafeFailureRatherThanThrowing() {
        UUID organizationId = UUID.randomUUID();
        OrganizationCalendarConnection connection = connectedConnection(organizationId);
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.of(connection));
        when(tokenRefreshService.getValidAccessToken(any())).thenThrow(new CalendarReauthRequiredException());
        stubLockToRunInline();
        LocalDate monday = nextMonday();

        BookingRequest request = new BookingRequest(organizationId, UUID.randomUUID(), UUID.randomUUID(), null, "Jane Doe", null, null, at(monday, 10), at(monday, 10, 30), "UTC");
        BookingResult result = provider.book(request, CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("reconnect");
    }

    private LocalDate nextMonday() {
        LocalDate date = LocalDate.now().plusDays(1);
        while (date.getDayOfWeek() != DayOfWeek.MONDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    private Instant at(LocalDate date, int hour) {
        return at(date, hour, 0);
    }

    private Instant at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(java.time.ZoneId.of("UTC")).toInstant();
    }
}
