package com.aiagent.platform.appointment.dto;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record AppointmentResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        String customerName,
        String customerEmail,
        String customerPhone,
        Instant startTime,
        Instant endTime,
        String timezone,
        String status,
        String provider,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
