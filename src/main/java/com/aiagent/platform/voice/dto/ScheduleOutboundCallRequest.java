package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.OutboundCallPurpose;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

public record ScheduleOutboundCallRequest(
        @NotNull UUID agentId,
        @NotBlank String phoneNumber,
        String customerIdentity,
        @NotNull OutboundCallPurpose purpose,
        @NotNull LocalDateTime scheduledAt,
        String timezone,
        UUID relatedLeadId,
        UUID relatedAppointmentId) {
}
