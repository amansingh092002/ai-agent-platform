package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.appointment.AppointmentConfig;
import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context, {@link AgentToolRepository} mocked. Malformed/missing per-agent configuration must always fall back to safe defaults, never crash a chat request. */
class AppointmentConfigResolverTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void anAgentThatNeverConfiguredCheckAvailabilityGetsTheDefaults() {
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        when(repository.findByAgentIdAndToolName(agentId, "check_availability")).thenReturn(Optional.empty());

        AppointmentConfig config = new AppointmentConfigResolver(repository, objectMapper).resolve(agentId);

        assertThat(config).isEqualTo(AppointmentConfig.defaults());
    }

    @Test
    void aValidStoredConfigurationIsParsedCorrectly() {
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool stored = new AgentTool();
        stored.setConfigurationJson("{\"timezone\":\"America/New_York\",\"businessStartHour\":8,\"businessEndHour\":18,"
                + "\"slotDurationMinutes\":45,\"workingDays\":[\"MONDAY\",\"WEDNESDAY\",\"FRIDAY\"]}");
        when(repository.findByAgentIdAndToolName(agentId, "check_availability")).thenReturn(Optional.of(stored));

        AppointmentConfig config = new AppointmentConfigResolver(repository, objectMapper).resolve(agentId);

        assertThat(config.timezone()).isEqualTo("America/New_York");
        assertThat(config.businessStartHour()).isEqualTo(8);
        assertThat(config.businessEndHour()).isEqualTo(18);
        assertThat(config.slotDurationMinutes()).isEqualTo(45);
        assertThat(config.workingDays()).isEqualTo(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));
    }

    @Test
    void malformedJsonFallsBackToDefaultsRatherThanThrowing() {
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool stored = new AgentTool();
        stored.setConfigurationJson("not json at all");
        when(repository.findByAgentIdAndToolName(agentId, "check_availability")).thenReturn(Optional.of(stored));

        AppointmentConfig config = new AppointmentConfigResolver(repository, objectMapper).resolve(agentId);

        assertThat(config).isEqualTo(AppointmentConfig.defaults());
    }

    @Test
    void nonsensicalBusinessHoursFallBackToDefaultsRatherThanProducingAnInvalidSchedule() {
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool stored = new AgentTool();
        stored.setConfigurationJson("{\"businessStartHour\":20,\"businessEndHour\":9}"); // end before start
        when(repository.findByAgentIdAndToolName(agentId, "check_availability")).thenReturn(Optional.of(stored));

        AppointmentConfig config = new AppointmentConfigResolver(repository, objectMapper).resolve(agentId);

        assertThat(config).isEqualTo(AppointmentConfig.defaults());
    }
}
