package com.aiagent.platform.customer360.dto;

import com.aiagent.platform.appointment.Appointment;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.customer360.CustomerActivityType;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.lead.Lead;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One unified Customer 360 timeline row (section 15) -- {@code occurredAt} is always the source
 * record's own {@code createdAt} (when the activity was recorded), never a future-dated field
 * like an appointment's own {@code startTime}, so the timeline always reads as "what happened,
 * in order," not a schedule.
 */
public record CustomerTimelineEntry(CustomerActivityType type, UUID id, LocalDateTime occurredAt, String summary) {

    public static CustomerTimelineEntry fromConversation(Conversation conversation) {
        return new CustomerTimelineEntry(
                CustomerActivityType.CONVERSATION,
                conversation.getId(),
                conversation.getCreatedAt(),
                "Conversation started via " + conversation.getChannel() + " (" + conversation.getStatus() + ")");
    }

    public static CustomerTimelineEntry fromLead(Lead lead) {
        return new CustomerTimelineEntry(
                CustomerActivityType.LEAD, lead.getId(), lead.getCreatedAt(), "Lead captured (status: " + lead.getStatus() + ")");
    }

    public static CustomerTimelineEntry fromAppointment(Appointment appointment) {
        return new CustomerTimelineEntry(
                CustomerActivityType.APPOINTMENT,
                appointment.getId(),
                appointment.getCreatedAt(),
                "Appointment " + appointment.getStatus() + " for " + appointment.getStartTime());
    }

    public static CustomerTimelineEntry fromJourneyExecution(JourneyExecution execution) {
        String reason = execution.getEndedReason() != null ? ", reason: " + execution.getEndedReason() : "";
        return new CustomerTimelineEntry(
                CustomerActivityType.JOURNEY_EXECUTION,
                execution.getId(),
                execution.getCreatedAt(),
                "Journey execution " + execution.getStatus() + reason);
    }
}
