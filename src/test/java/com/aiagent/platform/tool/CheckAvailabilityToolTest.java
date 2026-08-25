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
import com.aiagent.platform.appointment.TimeSlot;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context, {@link AppointmentService}/{@link AppointmentConfigResolver} mocked. */
class CheckAvailabilityToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext context() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1");
    }

    @Test
    void returnsTheSlotsTheServiceActuallyComputedNeverInventingAny() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        ToolExecutionContext context = context();
        AppointmentConfig config = AppointmentConfig.defaults();
        when(configResolver.resolve(context.agentId())).thenReturn(config);
        LocalDate date = LocalDate.of(2027, 3, 15);
        Instant slotStart = Instant.parse("2027-03-15T09:00:00Z");
        when(appointmentService.checkAvailability(eq(context.organizationId()), eq(context.agentId()), eq(date), eq(config)))
                .thenReturn(List.of(new TimeSlot(slotStart, slotStart.plusSeconds(1800))));

        CheckAvailabilityTool tool = new CheckAvailabilityTool(appointmentService, configResolver, objectMapper);
        var arguments = objectMapper.readTree("{\"date\":\"2027-03-15\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"count\":1").contains(slotStart.toString());
    }

    @Test
    void aMalformedDateFailsSafelyWithoutCallingTheService() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        CheckAvailabilityTool tool = new CheckAvailabilityTool(appointmentService, configResolver, objectMapper);
        var arguments = objectMapper.readTree("{\"date\":\"not-a-date\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        verify(appointmentService, never()).checkAvailability(any(), any(), any(), any());
    }

    @Test
    void anInvalidTimezoneOverrideFailsSafely() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        when(configResolver.resolve(any())).thenReturn(AppointmentConfig.defaults());
        CheckAvailabilityTool tool = new CheckAvailabilityTool(appointmentService, configResolver, objectMapper);
        var arguments = objectMapper.readTree("{\"date\":\"2027-03-15\",\"timezone\":\"Not/AZone\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        verify(appointmentService, never()).checkAvailability(any(), any(), any(), any());
    }

    @Test
    void anUnexpectedExceptionFromTheServiceNeverPropagatesAndBecomesASafeFailure() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        when(configResolver.resolve(any())).thenReturn(AppointmentConfig.defaults());
        when(appointmentService.checkAvailability(any(), any(), any(), any())).thenThrow(new RuntimeException("connection reset -- internal detail"));
        CheckAvailabilityTool tool = new CheckAvailabilityTool(appointmentService, configResolver, objectMapper);
        var arguments = objectMapper.readTree("{\"date\":\"2027-03-15\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("internal detail");
    }

    @Test
    void alwaysResolvesConfigurationUsingTheTrustedAgentIdFromContextNeverFromArguments() {
        AppointmentService appointmentService = mock(AppointmentService.class);
        AppointmentConfigResolver configResolver = mock(AppointmentConfigResolver.class);
        ToolExecutionContext context = context();
        UUID forgedAgentId = UUID.randomUUID();
        when(configResolver.resolve(context.agentId())).thenReturn(AppointmentConfig.defaults());
        when(appointmentService.checkAvailability(any(), any(), any(), any())).thenReturn(List.of());

        CheckAvailabilityTool tool = new CheckAvailabilityTool(appointmentService, configResolver, objectMapper);
        var maliciousArguments = objectMapper.readTree("{\"date\":\"2027-03-15\",\"agentId\":\"" + forgedAgentId + "\"}");

        tool.execute(maliciousArguments, context);

        verify(configResolver).resolve(context.agentId());
        verify(configResolver, never()).resolve(forgedAgentId);
        verify(appointmentService).checkAvailability(eq(context.organizationId()), eq(context.agentId()), any(), any());
    }
}
