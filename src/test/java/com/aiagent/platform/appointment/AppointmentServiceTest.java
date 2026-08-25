package com.aiagent.platform.appointment;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (not mocked): overlap prevention is a real {@code EXCLUDE USING gist} constraint
 * (see V16), and this is the one place worth proving it actually rejects a concurrent-looking
 * double booking rather than just trusting the SQL was written correctly.
 */
@SpringBootTest
@Transactional
class AppointmentServiceTest {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private UUID organizationId;
    private UUID agentId;
    private static final AppointmentConfig CONFIG = AppointmentConfig.defaults(); // UTC, 9-17, 30 min, Mon-Fri

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Appt Test Org " + UUID.randomUUID());
        organization.setSlug("appt-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Appt Test Agent");
        agent.setSystemPrompt("You are a scheduling assistant.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();
    }

    /** The next date, strictly after today, that is a Monday-Friday working day in UTC -- avoids weekend flakiness without needing a Clock abstraction. */
    private LocalDate nextWorkingDay() {
        LocalDate date = ZonedDateTime.now(ZoneId.of("UTC")).toLocalDate().plusDays(1);
        while (!CONFIG.workingDays().contains(date.getDayOfWeek())) {
            date = date.plusDays(1);
        }
        return date;
    }

    private Instant at(LocalDate date, int hour) {
        return ZonedDateTime.of(date, LocalTime.of(hour, 0), ZoneId.of("UTC")).toInstant();
    }

    @Test
    void availabilityOnAFutureWorkingDayReturnsSlotsWithinBusinessHours() {
        LocalDate date = nextWorkingDay();

        List<TimeSlot> slots = appointmentService.checkAvailability(organizationId, agentId, date, CONFIG);

        assertThat(slots).isNotEmpty();
        assertThat(slots.get(0).start()).isEqualTo(at(date, 9));
        assertThat(slots.get(slots.size() - 1).end()).isEqualTo(at(date, 17));
    }

    @Test
    void availabilityOnANonWorkingDayIsAlwaysEmpty() {
        LocalDate date = nextWorkingDay();
        while (CONFIG.workingDays().contains(date.getDayOfWeek())) {
            date = date.plusDays(1);
        }

        assertThat(appointmentService.checkAvailability(organizationId, agentId, date, CONFIG)).isEmpty();
    }

    @Test
    void availabilityOnAPastDateIsAlwaysEmpty() {
        LocalDate pastDate = LocalDate.of(2020, 1, 6); // a Monday, safely in the past

        assertThat(appointmentService.checkAvailability(organizationId, agentId, pastDate, CONFIG)).isEmpty();
    }

    @Test
    void aBookedSlotNoLongerAppearsAsAvailable() {
        LocalDate date = nextWorkingDay();
        BookingResult booking = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 10), "UTC", CONFIG);
        assertThat(booking.success()).isTrue();

        List<TimeSlot> slots = appointmentService.checkAvailability(organizationId, agentId, date, CONFIG);

        assertThat(slots).noneMatch(slot -> slot.start().equals(at(date, 10)));
    }

    @Test
    void bookingAValidFutureSlotSucceedsAndPersistsAnAppointment() {
        LocalDate date = nextWorkingDay();

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", "555-1234", at(date, 11), "UTC", CONFIG);

        assertThat(result.success()).isTrue();
        assertThat(result.appointmentId()).isNotNull();
        Appointment saved = appointmentRepository.findById(result.appointmentId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(saved.getOrganizationId()).isEqualTo(organizationId);
        assertThat(saved.getAgentId()).isEqualTo(agentId);
    }

    @Test
    void bookingATimeInThePastIsRejected() {
        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, Instant.now().minusSeconds(3600), "UTC", CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("past");
    }

    @Test
    void bookingOutsideBusinessHoursIsRejected() {
        LocalDate date = nextWorkingDay();

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 20), "UTC", CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("business hours");
    }

    @Test
    void bookingOnANonWorkingDayIsRejected() {
        LocalDate date = nextWorkingDay();
        while (CONFIG.workingDays().contains(date.getDayOfWeek())) {
            date = date.plusDays(1);
        }
        Instant weekendTime = at(date, 10);

        BookingResult result = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, weekendTime, "UTC", CONFIG);

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("business days");
    }

    @Test
    void aSecondOverlappingBookingForTheSameAgentIsRejectedByTheDatabaseConstraint() {
        LocalDate date = nextWorkingDay();
        BookingResult first = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 10), "UTC", CONFIG);
        assertThat(first.success()).isTrue();

        BookingResult second = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "John Smith", "john@example.com", null, at(date, 10), "UTC", CONFIG);

        assertThat(second.success()).isFalse();
        assertThat(second.errorMessage()).containsIgnoringCase("no longer available");
    }

    @Test
    void twoDifferentAgentsCanBookTheExactSameTimeSlotIndependently() {
        Agent otherAgent = new Agent();
        otherAgent.setOrganizationId(organizationId);
        otherAgent.setName("Other Appt Agent");
        otherAgent.setSystemPrompt("You are helpful.");
        otherAgent.setModel("claude-sonnet-5");
        otherAgent.setProvider(LlmProviderType.ANTHROPIC);
        otherAgent.setTemperature(0.7);
        otherAgent.setMaxTokens(500);
        otherAgent.setStatus(AgentStatus.ACTIVE);
        UUID otherAgentId = agentRepository.save(otherAgent).getId();
        LocalDate date = nextWorkingDay();

        BookingResult first = appointmentService.bookAppointment(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 10), "UTC", CONFIG);
        BookingResult second = appointmentService.bookAppointment(
                organizationId, otherAgentId, UUID.randomUUID(), "John Smith", "john@example.com", null, at(date, 10), "UTC", CONFIG);

        assertThat(first.success()).isTrue();
        assertThat(second.success()).isTrue();
    }
}
