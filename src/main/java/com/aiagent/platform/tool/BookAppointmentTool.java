package com.aiagent.platform.tool;

import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.appointment.BookingResult;
import com.aiagent.platform.crm.CrmSyncService;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.llm.ToolDefinition;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Books an appointment slot. Never claims a booking succeeded unless {@link
 * AppointmentService#bookAppointment} actually returned a durable success -- see {@link
 * BookingResult}'s Javadoc. Which system actually fulfills the booking (this application's own
 * {@code InternalBookingProvider}, or Google Calendar via {@code GoogleCalendarBookingProvider})
 * is decided per-organization by {@code BookingProviderResolver} -- this tool has no knowledge of
 * which one is used and no provider-specific logic (see {@code BookingProvider}'s Javadoc).
 *
 * <p><strong>Security:</strong> {@code organizationId}/{@code agentId}/{@code conversationId}
 * always come from the trusted {@link ToolExecutionContext}, never from {@code arguments} --
 * matching every other tool in this codebase.
 *
 * <p><strong>CRM sync (Phase H, best-effort):</strong> after a successful booking, if a lead was
 * already captured for this conversation AND a CRM is connected AND synchronized, a note
 * summarizing the appointment is added to that CRM record. This is deliberately best-effort and
 * silent on failure -- see {@link #syncAppointmentToCrmBestEffort} -- a CRM problem must never
 * affect whether the booking itself is reported as successful; the local appointment (already
 * durably committed by {@link AppointmentService#bookAppointment} at this point) remains
 * authoritative regardless.
 */
@Component
public class BookAppointmentTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(BookAppointmentTool.class);
    private static final String NAME = "book_appointment";
    private static final DateTimeFormatter NOTE_TIME_FORMAT = DateTimeFormatter.ISO_INSTANT;

    private final AppointmentService appointmentService;
    private final AppointmentConfigResolver configResolver;
    private final LeadRepository leadRepository;
    private final CrmSyncService crmSyncService;
    private final ObjectMapper objectMapper;

    public BookAppointmentTool(
            AppointmentService appointmentService,
            AppointmentConfigResolver configResolver,
            LeadRepository leadRepository,
            CrmSyncService crmSyncService,
            ObjectMapper objectMapper) {
        this.appointmentService = appointmentService;
        this.configResolver = configResolver;
        this.leadRepository = leadRepository;
        this.crmSyncService = crmSyncService;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Book an appointment at a specific, already-confirmed-available start time. Always call "
                        + "check_availability first and only book a time it actually returned -- never invent a time.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "customerName", Map.of("type", "string", "description", "The customer's full name."),
                                "customerEmail", Map.of("type", "string", "description", "The customer's email address, if provided."),
                                "customerPhone", Map.of("type", "string", "description", "The customer's phone number, if provided."),
                                "startTime", Map.of("type", "string", "description", "The exact slot start time, as an ISO-8601 instant (e.g. from check_availability's output)."),
                                "timezone", Map.of("type", "string", "description", "IANA timezone the customer confirmed the time in.")),
                        "required", List.of("customerName", "startTime")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Book Appointment", ToolCategory.CALENDAR, ToolRiskLevel.HIGH_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String customerName = arguments.path("customerName").asString(null);
        String customerEmail = arguments.path("customerEmail").asString(null);
        String customerPhone = arguments.path("customerPhone").asString(null);
        String startTimeText = arguments.path("startTime").asString("");
        String timezone = arguments.path("timezone").asString(null);

        Instant startTime;
        try {
            startTime = Instant.parse(startTimeText);
        } catch (DateTimeParseException ex) {
            return ToolExecutionOutcome.failure("startTime must be a valid ISO-8601 instant");
        }

        if (context.dryRun()) {
            String simulatedJson = objectMapper.writeValueAsString(Map.of(
                    "appointmentId", "00000000-0000-0000-0000-000000000000",
                    "startTime", startTime.toString(),
                    "status", "BOOKED",
                    "simulated", true));
            return ToolExecutionOutcome.success(simulatedJson);
        }

        try {
            AppointmentConfig config = configResolver.resolve(context.agentId());
            BookingResult result = appointmentService.bookAppointment(
                    context.organizationId(), context.agentId(), context.conversationId(),
                    customerName, customerEmail, customerPhone, startTime, timezone, config);

            if (!result.success()) {
                return ToolExecutionOutcome.failure(result.errorMessage());
            }
            syncAppointmentToCrmBestEffort(context, result);
            String resultJson = objectMapper.writeValueAsString(Map.of(
                    "appointmentId", result.appointmentId().toString(),
                    "startTime", result.startTime().toString(),
                    "endTime", result.endTime().toString(),
                    "status", "BOOKED"));
            return ToolExecutionOutcome.success(resultJson);
        } catch (RuntimeException ex) {
            log.error(
                    "Book appointment tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Booking the appointment failed");
        }
    }

    /** Never lets a CRM problem affect the booking's own success -- see the class Javadoc. Only attempts a sync when a lead already exists for this conversation; does not capture one. */
    private void syncAppointmentToCrmBestEffort(ToolExecutionContext context, BookingResult booking) {
        try {
            Optional<Lead> lead = leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(
                    context.organizationId(), context.conversationId());
            if (lead.isEmpty()) {
                return;
            }
            String note = "Appointment booked: " + NOTE_TIME_FORMAT.format(booking.startTime());
            crmSyncService.addNote(context.organizationId(), lead.get().getId(), note);
        } catch (RuntimeException ex) {
            log.warn(
                    "Best-effort CRM appointment sync failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
        }
    }
}
