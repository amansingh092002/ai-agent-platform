package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.AfterHoursBehavior;
import com.aiagent.platform.voice.AgentVoiceConfig;

public record AgentVoiceConfigResponse(
        boolean voiceEnabled,
        String voiceProvider,
        String voiceId,
        String language,
        double speakingRate,
        String greeting,
        boolean interruptionEnabled,
        int maxCallDurationSeconds,
        String fallbackMessage,
        String businessHoursStart,
        String businessHoursEnd,
        String businessHoursTimezone,
        AfterHoursBehavior afterHoursBehavior,
        boolean transcriptStorageEnabled) {

    public static AgentVoiceConfigResponse defaults() {
        return new AgentVoiceConfigResponse(
                false, "TWILIO", null, "en-US", 1.0, null, true, 600, null, null, null, "UTC",
                AfterHoursBehavior.VOICEMAIL_MESSAGE, true);
    }

    public static AgentVoiceConfigResponse from(AgentVoiceConfig config) {
        return new AgentVoiceConfigResponse(
                config.isVoiceEnabled(), config.getVoiceProvider().name(), config.getVoiceId(), config.getLanguage(),
                config.getSpeakingRate(), config.getGreeting(), config.isInterruptionEnabled(), config.getMaxCallDurationSeconds(),
                config.getFallbackMessage(), config.getBusinessHoursStart(), config.getBusinessHoursEnd(),
                config.getBusinessHoursTimezone(), config.getAfterHoursBehavior(), config.isTranscriptStorageEnabled());
    }
}
