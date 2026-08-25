package com.aiagent.platform.voice;

/** Deliberately does not model every provider-specific sub-state (see the phase's own "do not over-model provider-specific states" instruction) -- {@code TwilioTelephonyProvider} maps Twilio's own status vocabulary down to exactly these. */
public enum VoiceSessionStatus {
    RINGING,
    CONNECTED,
    IN_PROGRESS,
    WAITING,
    COMPLETED,
    FAILED,
    TRANSFERRED,
    NO_ANSWER,
    BUSY,
    CANCELED
}
