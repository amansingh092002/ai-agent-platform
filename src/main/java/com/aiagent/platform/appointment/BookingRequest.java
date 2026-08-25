package com.aiagent.platform.appointment;

import java.time.Instant;
import java.util.UUID;

/** {@code organizationId}/{@code agentId}/{@code conversationId} must always originate from a trusted {@code ToolExecutionContext}, never from tool-call arguments -- see {@code BookAppointmentTool}. */
public record BookingRequest(
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        String customerName,
        String customerEmail,
        String customerPhone,
        Instant startTime,
        Instant endTime,
        String timezone) {
}
