package com.aiagent.platform.voice;

/** Never at application startup -- {@code TWILIO_ACCOUNT_SID}/{@code TWILIO_AUTH_TOKEN}/etc are read lazily, only when a voice operation is actually attempted (mirrors {@code WhatsAppNotConfiguredException}). */
public class VoiceNotConfiguredException extends RuntimeException {
    public VoiceNotConfiguredException(String message) {
        super(message);
    }
}
