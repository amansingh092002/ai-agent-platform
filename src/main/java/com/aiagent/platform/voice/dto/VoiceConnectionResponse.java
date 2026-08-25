package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.OrganizationVoiceConnection;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import java.util.UUID;

/**
 * Never carries a telephony credential -- there is none to carry (see {@code
 * OrganizationVoiceConnection}'s Javadoc: the platform's Twilio account is a single, shared,
 * environment-configured credential, never per-organization).
 *
 * <p>{@code realtimeVoiceAvailable}/{@code llmStreamingAvailable} both reflect the SAME
 * platform-wide checks {@code VoiceWebhookService}/{@code RealtimeVoiceOrchestrator} actually act
 * on (see {@code RealtimeVoiceAvailability}) -- neither is a per-organization setting, so both are
 * identical across every organization's response. Together they distinguish this application's
 * three call experiences: {@code Standard} (neither flag), {@code Real-time Audio} (only {@code
 * realtimeVoiceAvailable}), and {@code Full Real-time Agent} (both).
 */
public record VoiceConnectionResponse(
        VoiceConnectionStatus status, String provider, String phoneNumber, UUID defaultAgentId, String transferPhoneNumber,
        boolean realtimeVoiceAvailable, boolean llmStreamingAvailable) {

    public static VoiceConnectionResponse notConnected(boolean realtimeVoiceAvailable, boolean llmStreamingAvailable) {
        return new VoiceConnectionResponse(VoiceConnectionStatus.NOT_CONNECTED, null, null, null, null, realtimeVoiceAvailable, llmStreamingAvailable);
    }

    public static VoiceConnectionResponse from(OrganizationVoiceConnection connection, boolean realtimeVoiceAvailable, boolean llmStreamingAvailable) {
        return new VoiceConnectionResponse(
                connection.getStatus(), connection.getProvider().name(), connection.getPhoneNumber(),
                connection.getDefaultAgentId(), connection.getTransferPhoneNumber(), realtimeVoiceAvailable, llmStreamingAvailable);
    }
}
