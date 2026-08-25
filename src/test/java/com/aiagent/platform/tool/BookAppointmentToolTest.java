package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.appointment.BookingResult;
import com.aiagent.platform.crm.CrmSyncService;
import com.aiagent.platform.lead.LeadRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context, {@link AppointmentService}/{@link AppointmentConfigResolver} mocked. */
class BookAppointmentToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext trustedContext(UUID organizationId, UUID agentId, UUID conversationId) {
        return new ToolExecutionContext(organizationId, agentId, conversationId, "visitor-1", "req-1");
    }

    @Test
    void aSuccessfulBookingReturnsAStructuredConfirmation() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        when(configResolver.resolve(agentId)).thenReturn(AppointmentConfig.defaults());
        UUID appointmentId = UUID.randomUUID();
        Instant start = Instant.parse("2027-03-15T10:00:00Z");
        Instant end = Instant.parse("2027-03-15T10:30:00Z");
        when(appointmentService.bookAppointment(eq(organizationId), eq(agentId), eq(conversationId), any(), any(), any(), any(), any(), any()))
                .thenReturn(BookingResult.success(appointmentId, start, end));

        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var arguments = objectMapper.readTree("{\"customerName\":\"Jane Doe\",\"startTime\":\"2027-03-15T10:00:00Z\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, agentId, conversationId));

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains(appointmentId.toString()).contains("\"status\":\"BOOKED\"");
    }

    @Test
    void aServiceReportedFailureIsRelayedAsASafeFailureNeverClaimingSuccess() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        when(configResolver.resolve(any())).thenReturn(AppointmentConfig.defaults());
        when(appointmentService.bookAppointment(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(BookingResult.failure("This time slot is no longer available. Please choose another."));

        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var arguments = objectMapper.readTree("{\"customerName\":\"Jane Doe\",\"startTime\":\"2027-03-15T10:00:00Z\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).contains("no longer available");
    }

    @Test
    void aDryRunContextNeverCallsTheRealBookingServiceAndReturnsASimulatedResult() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var arguments = objectMapper.readTree("{\"customerName\":\"Jane Doe\",\"startTime\":\"2027-03-15T10:00:00Z\"}");
        ToolExecutionContext dryRunContext = new ToolExecutionContext(organizationId, agentId, conversationId, "visitor-1", "req-1", true);

        ToolExecutionOutcome outcome = tool.execute(arguments, dryRunContext);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"simulated\":true");
        verify(appointmentService, never()).bookAppointment(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aMalformedStartTimeFailsSafelyWithoutCallingTheService() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var arguments = objectMapper.readTree("{\"customerName\":\"Jane Doe\",\"startTime\":\"not-a-time\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        verify(appointmentService, never()).bookAppointment(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void anUnexpectedExceptionNeverPropagatesAndBecomesASafeFailure() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        when(configResolver.resolve(any())).thenReturn(AppointmentConfig.defaults());
        when(appointmentService.bookAppointment(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("constraint violation -- internal detail"));
        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var arguments = objectMapper.readTree("{\"customerName\":\"Jane Doe\",\"startTime\":\"2027-03-15T10:00:00Z\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("internal detail");
    }

    /** The core security test, matching every other tool: forged tenant ids inside tool-call arguments must have zero effect. */
    @Test
    void forgedOrganizationAgentAndConversationIdsInsideToolArgumentsAreCompletelyIgnored() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        UUID realOrganizationId = UUID.randomUUID();
        UUID realAgentId = UUID.randomUUID();
        UUID realConversationId = UUID.randomUUID();
        UUID forgedOrganizationId = UUID.randomUUID();
        when(configResolver.resolve(realAgentId)).thenReturn(AppointmentConfig.defaults());
        when(appointmentService.bookAppointment(eq(realOrganizationId), eq(realAgentId), eq(realConversationId), any(), any(), any(), any(), any(), any()))
                .thenReturn(BookingResult.failure("no availability"));

        BookAppointmentTool tool = new BookAppointmentTool(
                appointmentService, configResolver, mock(LeadRepository.class), mock(CrmSyncService.class), objectMapper);
        var maliciousArguments = objectMapper.readTree(
                "{\"customerName\":\"Jane Doe\",\"startTime\":\"2027-03-15T10:00:00Z\",\"organizationId\":\"" + forgedOrganizationId + "\"}");

        tool.execute(maliciousArguments, trustedContext(realOrganizationId, realAgentId, realConversationId));

        verify(appointmentService).bookAppointment(eq(realOrganizationId), eq(realAgentId), eq(realConversationId), any(), any(), any(), any(), any(), any());
        verify(appointmentService, never()).bookAppointment(eq(forgedOrganizationId), any(), any(), any(), any(), any(), any(), any(), any());
    }
}
