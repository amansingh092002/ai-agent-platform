package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.OutboundCallPurpose;
import com.aiagent.platform.voice.OutboundCallSchedule;
import com.aiagent.platform.voice.OutboundCallScheduleStatus;
import java.time.LocalDateTime;
import java.util.UUID;

public record OutboundCallScheduleResponse(
        UUID id,
        UUID agentId,
        String phoneNumber,
        OutboundCallPurpose purpose,
        LocalDateTime scheduledAt,
        String timezone,
        OutboundCallScheduleStatus status,
        int attempts,
        UUID voiceSessionId) {

    public static OutboundCallScheduleResponse from(OutboundCallSchedule schedule) {
        return new OutboundCallScheduleResponse(
                schedule.getId(), schedule.getAgentId(), schedule.getPhoneNumber(), schedule.getPurpose(), schedule.getScheduledAt(),
                schedule.getTimezone(), schedule.getStatus(), schedule.getAttempts(), schedule.getVoiceSessionId());
    }
}
