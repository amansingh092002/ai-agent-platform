package com.aiagent.platform.voice;

/** Only {@link #TWILIO} is implemented in this phase -- kept as its own enum, not a hardcoded literal, so a future provider (Vonage, ...) does not require a schema change. Mirrors {@code CalendarProvider}/{@code CrmProviderType}/{@code WhatsAppProviderType} exactly. */
public enum VoiceProviderType {
    TWILIO
}
