package com.aiagent.platform.voice.dto;

import jakarta.validation.constraints.NotBlank;

/** {@code phoneNumber} must already be a real number under the platform's own Twilio account -- verified server-side (see {@code VoiceOnboardingService#connect}) before ever being trusted or persisted, never taken on faith from the request alone. */
public record ConnectVoiceRequest(@NotBlank String phoneNumber) {
}
