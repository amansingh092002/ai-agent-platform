package com.aiagent.platform.instagram;

/** Mirrors {@code WhatsAppEncryptionNotConfiguredException}/{@code CalendarEncryptionNotConfiguredException} exactly. */
public class InstagramEncryptionNotConfiguredException extends RuntimeException {

    public InstagramEncryptionNotConfiguredException(String message) {
        super(message);
    }
}
