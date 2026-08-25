package com.aiagent.platform.appointment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.CalendarCredentialStore;
import com.aiagent.platform.calendar.CalendarProvider;
import com.aiagent.platform.calendar.GoogleBusyInterval;
import com.aiagent.platform.calendar.GoogleCalendarApiClient;
import com.aiagent.platform.calendar.GoogleCalendarEventRequest;
import com.aiagent.platform.calendar.GoogleEventCreationResult;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;
import com.aiagent.platform.calendar.OrganizationCalendarConnectionRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves the whole real stack -- {@code AppointmentService} -&gt; {@code BookingProviderResolver}
 * -&gt; {@code GoogleCalendarBookingProvider} -- actually routes to Google (not {@code
 * InternalBookingProvider}) once an organization has a CONNECTED, calendar-selected connection,
 * with only {@link GoogleCalendarApiClient} mocked. {@code AppointmentServiceTest} already proves
 * the same real stack falls back to {@code InternalBookingProvider} when no connection exists.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CALENDAR_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class GoogleCalendarBookingFlowIntegrationTest {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private OrganizationCalendarConnectionRepository connectionRepository;

    @Autowired
    private CalendarCredentialStore credentialStore;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private GoogleCalendarApiClient apiClient;

    private static final AppointmentConfig CONFIG = AppointmentConfig.defaults();

    private UUID organizationId;
    private UUID agentId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Google Booking Flow Org " + UUID.randomUUID());
        organization.setSlug("google-booking-flow-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Google Booking Flow Agent");
        agent.setSystemPrompt("You are a scheduling assistant.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();

        OrganizationCalendarConnection connection = new OrganizationCalendarConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CalendarProvider.GOOGLE);
        connection.setExternalAccountId("owner@example.com");
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("ya29.access"));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken("1//refresh"));
        connection.setAccessTokenExpiresAt(Instant.now().plusSeconds(3600));
        connection.setSelectedCalendarId("primary");
        connection.setStatus(CalendarConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
    }

    private LocalDate nextWorkingDay() {
        LocalDate date = ZonedDateTime.now(ZoneId.of("UTC")).toLocalDate().plusDays(1);
        while (!CONFIG.workingDays().contains(date.getDayOfWeek())) {
            date = date.plusDays(1);
        }
        return date;
    }

    private Instant at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(ZoneId.of("UTC")).toInstant();
    }

    @Test
    void availabilityForAConnectedOrganizationComesFromGoogleFreeBusyNotTheInternalProvider() {
        LocalDate date = nextWorkingDay();
        when(apiClient.queryFreeBusy(eq("ya29.access"), eq("primary"), any(), any()))
                .thenReturn(List.of(new GoogleBusyInterval(at(date, 10), at(date, 10).plusSeconds(1800))));

        List<TimeSlot> slots = appointmentService.checkAvailability(organizationId, agentId, date, CONFIG);

        assertThat(slots).noneMatch(slot -> slot.start().equals(at(date, 10)));
        assertThat(slots).anyMatch(slot -> slot.start().equals(at(date, 9)));
    }

    @Test
    void bookingForAConnectedOrganizationCreatesARealGoogleEventAndPersistsProviderNeutralFields() {
        LocalDate date = nextWorkingDay();
        Instant start = at(date, 11);
        when(apiClient.queryFreeBusy(eq("ya29.access"), eq("primary"), eq(start), any())).thenReturn(List.of());
        when(apiClient.insertEvent(eq("ya29.access"), eq("primary"), any(GoogleCalendarEventRequest.class)))
                .thenReturn(new GoogleEventCreationResult("evt_flow_1", "confirmed"));

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, start, "UTC", CONFIG);

        assertThat(result.success()).isTrue();
        Appointment saved = appointmentRepository.findById(result.appointmentId()).orElseThrow();
        assertThat(saved.getProvider()).isEqualTo(BookingProviderType.GOOGLE);
        assertThat(saved.getExternalEventId()).isEqualTo("evt_flow_1");
        assertThat(saved.getExternalCalendarId()).isEqualTo("primary");
    }

    @Test
    void aSlotGoogleReportsAsBusyAtBookingTimeFailsSafelyEvenIfNotYetReflectedLocally() {
        LocalDate date = nextWorkingDay();
        Instant start = at(date, 14);
        when(apiClient.queryFreeBusy(eq("ya29.access"), eq("primary"), eq(start), any()))
                .thenReturn(List.of(new GoogleBusyInterval(start, start.plusSeconds(1800))));

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, start, "UTC", CONFIG);

        assertThat(result.success()).isFalse();
        verify(apiClient, never()).insertEvent(anyString(), anyString(), any());
        assertThat(appointmentRepository.findAll()).isEmpty();
    }

    @Test
    void anErrorStatusConnectionRefusesToBookThroughEitherProviderRatherThanSilentlyFallingBackToInternal() {
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE).orElseThrow();
        connection.setStatus(CalendarConnectionStatus.ERROR);
        connectionRepository.save(connection);
        LocalDate date = nextWorkingDay();

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 11), "UTC", CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("reconnect");
        verify(apiClient, never()).insertEvent(anyString(), anyString(), any());
        assertThat(appointmentRepository.findAll()).isEmpty();
    }
}
