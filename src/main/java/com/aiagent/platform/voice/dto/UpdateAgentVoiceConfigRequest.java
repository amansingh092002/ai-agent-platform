package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.AfterHoursBehavior;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateAgentVoiceConfigRequest(
        @NotNull Boolean voiceEnabled,
        @Size(max = 100) String voiceId,
        @Size(max = 20) String language,
        @DecimalMin("0.5") @DecimalMax("2.0") Double speakingRate,
        @Size(max = 500) String greeting,
        @NotNull Boolean interruptionEnabled,
        @Min(30) @Max(3600) Integer maxCallDurationSeconds,
        @Size(max = 500) String fallbackMessage,
        String businessHoursStart,
        String businessHoursEnd,
        @Size(max = 50) String businessHoursTimezone,
        @NotNull AfterHoursBehavior afterHoursBehavior,
        @NotNull Boolean transcriptStorageEnabled) {
}
