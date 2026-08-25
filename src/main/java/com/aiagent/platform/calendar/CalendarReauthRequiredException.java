package com.aiagent.platform.calendar;

/** The connected Google account's refresh token is invalid/revoked -- the connection has been marked {@code ERROR}; the organization must reconnect. Never exposes token detail. */
public class CalendarReauthRequiredException extends RuntimeException {

    public CalendarReauthRequiredException() {
        super("Your Google Calendar connection needs attention. Please reconnect.");
    }
}
