package com.aiagent.platform.tool;

import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.appointment.TimeSlot;
import com.aiagent.platform.llm.ToolDefinition;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lets the model ask the backend which appointment slots are actually free on a given date --
 * the model must never invent availability itself; every slot returned here came from {@link
 * AppointmentService}, which in turn only reports what {@code InternalBookingProvider} computed
 * from real business hours and real existing bookings.
 */
@Component
public class CheckAvailabilityTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(CheckAvailabilityTool.class);
    private static final String NAME = "check_availability";

    private final AppointmentService appointmentService;
    private final AppointmentConfigResolver configResolver;
    private final ObjectMapper objectMapper;

    public CheckAvailabilityTool(AppointmentService appointmentService, AppointmentConfigResolver configResolver, ObjectMapper objectMapper) {
        this.appointmentService = appointmentService;
        this.configResolver = configResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Check which appointment time slots are actually available on a given date. Always use this "
                        + "instead of guessing or inventing availability -- only report times this tool actually returns.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "date", Map.of("type", "string", "description", "The date to check, as YYYY-MM-DD."),
                                "timezone", Map.of("type", "string", "description", "IANA timezone to report slots in, e.g. America/New_York. Defaults to the business's configured timezone.")),
                        "required", List.of("date")));
    }

    @Override
    public ToolMetadata metadata() {
        Map<String, Object> configurationSchema = Map.of(
                "type", "object",
                "properties", Map.of(
                        "timezone", Map.of("type", "string", "description", "IANA timezone, e.g. America/New_York."),
                        "businessStartHour", Map.of("type", "integer", "description", "Business day start hour (0-23)."),
                        "businessEndHour", Map.of("type", "integer", "description", "Business day end hour (1-24)."),
                        "slotDurationMinutes", Map.of("type", "integer", "description", "Appointment slot length in minutes."),
                        "workingDays", Map.of("type", "array", "description", "Working day names, e.g. [\"MONDAY\", \"TUESDAY\"].")),
                "required", List.of());
        return new ToolMetadata("Check Availability", ToolCategory.CALENDAR, ToolRiskLevel.READ_ONLY, true, configurationSchema);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String dateText = arguments.path("date").asString("");
        String timezoneOverride = arguments.path("timezone").asString(null);

        LocalDate date;
        try {
            date = LocalDate.parse(dateText);
        } catch (DateTimeParseException ex) {
            return ToolExecutionOutcome.failure("date must be a valid YYYY-MM-DD date");
        }

        try {
            AppointmentConfig config = configResolver.resolve(context.agentId());
            if (timezoneOverride != null && !timezoneOverride.isBlank()) {
                config = withTimezone(config, timezoneOverride);
            }
            List<TimeSlot> slots = appointmentService.checkAvailability(context.organizationId(), context.agentId(), date, config);
            List<String> startTimes = slots.stream().map(slot -> slot.start().toString()).toList();
            String resultJson = objectMapper.writeValueAsString(Map.of(
                    "date", dateText, "timezone", config.timezone(), "availableSlots", startTimes, "count", startTimes.size()));
            return ToolExecutionOutcome.success(resultJson);
        } catch (DateTimeException ex) {
            return ToolExecutionOutcome.failure("timezone must be a valid IANA timezone identifier");
        } catch (RuntimeException ex) {
            log.error(
                    "Check availability tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Checking availability failed");
        }
    }

    private AppointmentConfig withTimezone(AppointmentConfig config, String timezone) {
        ZoneId.of(timezone); // throws DateTimeException for an invalid zone id
        return new AppointmentConfig(timezone, config.businessStartHour(), config.businessEndHour(), config.slotDurationMinutes(), config.workingDays());
    }
}
