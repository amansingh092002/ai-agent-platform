package com.aiagent.platform.calendar;

/** Thrown the first time a token actually needs to be encrypted/decrypted with no (or an invalid) {@code APP_CALENDAR_ENCRYPTION_KEY} configured -- never at application startup, so local dev/other tests are unaffected until Google Calendar is actually used. */
public class CalendarEncryptionNotConfiguredException extends RuntimeException {

    public CalendarEncryptionNotConfiguredException(String message) {
        super(message);
    }
}
