package com.aiagent.platform.tool;

import com.aiagent.platform.appointment.AppointmentConfig;
import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Resolves the {@link AppointmentConfig} both {@code CheckAvailabilityTool} and {@code
 * BookAppointmentTool} must agree on. Configuration is deliberately read only from the {@code
 * check_availability} tool's own {@code AgentTool.configurationJson} -- not duplicated across
 * both tools' rows -- so the two can never be configured to disagree about business hours; {@code
 * book_appointment}'s own {@code AgentTool} row is still what independently controls whether
 * booking itself is enabled. Falls back to {@link AppointmentConfig#defaults()} whenever no
 * configuration was ever set, or the stored JSON is missing/malformed for a given field --
 * malformed per-agent configuration must never crash a chat request.
 */
@Component
public class AppointmentConfigResolver {

    private static final Logger log = LoggerFactory.getLogger(AppointmentConfigResolver.class);
    private static final String CONFIG_TOOL_NAME = "check_availability";

    private final AgentToolRepository agentToolRepository;
    private final ObjectMapper objectMapper;

    public AppointmentConfigResolver(AgentToolRepository agentToolRepository, ObjectMapper objectMapper) {
        this.agentToolRepository = agentToolRepository;
        this.objectMapper = objectMapper;
    }

    public AppointmentConfig resolve(UUID agentId) {
        return agentToolRepository.findByAgentIdAndToolName(agentId, CONFIG_TOOL_NAME)
                .map(AgentTool::getConfigurationJson)
                .filter(json -> json != null && !json.isBlank())
                .map(json -> parse(agentId, json))
                .orElseGet(AppointmentConfig::defaults);
    }

    private AppointmentConfig parse(UUID agentId, String json) {
        AppointmentConfig defaults = AppointmentConfig.defaults();
        try {
            JsonNode node = objectMapper.readTree(json);
            String timezone = node.path("timezone").asString(defaults.timezone());
            int start = node.path("businessStartHour").asInt(defaults.businessStartHour());
            int end = node.path("businessEndHour").asInt(defaults.businessEndHour());
            int duration = node.path("slotDurationMinutes").asInt(defaults.slotDurationMinutes());
            Set<DayOfWeek> workingDays = parseWorkingDays(node, defaults.workingDays());

            if (start < 0 || start > 23 || end <= start || end > 24 || duration < 5 || duration > 480) {
                log.warn("Invalid appointment configuration values for agentId={}, falling back to defaults", agentId);
                return defaults;
            }
            return new AppointmentConfig(timezone, start, end, duration, workingDays);
        } catch (RuntimeException ex) {
            log.warn("Failed to parse appointment configuration for agentId={}, falling back to defaults", agentId);
            return defaults;
        }
    }

    private Set<DayOfWeek> parseWorkingDays(JsonNode node, Set<DayOfWeek> defaultDays) {
        JsonNode workingDaysNode = node.path("workingDays");
        if (!workingDaysNode.isArray() || workingDaysNode.isEmpty()) {
            return defaultDays;
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        workingDaysNode.forEach(dayNode -> {
            try {
                days.add(DayOfWeek.valueOf(dayNode.asString("").toUpperCase()));
            } catch (IllegalArgumentException ignored) {
                // An unrecognized day name is skipped rather than failing the whole configuration.
            }
        });
        return days.isEmpty() ? defaultDays : days;
    }
}
