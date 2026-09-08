package com.aiagent.platform.appointment;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code organizationId}/{@code agentId}/{@code conversationId} must always originate from a
 * trusted {@code ToolExecutionContext}, never from tool-call arguments -- see {@code
 * BookAppointmentTool}. {@code customerId} is Phase Q1's Customer 360 anchor, derived by {@code
 * AppointmentService#bookAppointment} from the conversation's own already-resolved {@code
 * Conversation#getCustomerId()} -- {@code null} whenever that conversation has none (e.g. it
 * predates Phase Q1, or is an anonymous WEB visitor that never resolved to a customer).
 */
public record BookingRequest(
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        Instant startTime,
        Instant endTime,
        String timezone) {
}
