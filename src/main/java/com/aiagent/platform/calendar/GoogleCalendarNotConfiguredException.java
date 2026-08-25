package com.aiagent.platform.calendar;

/** Thrown the first time Google Calendar integration is actually used (never at application startup -- see {@code GoogleCalendarApiClient}'s Javadoc) with no {@code GOOGLE_CLIENT_ID}/{@code GOOGLE_CLIENT_SECRET} configured. */
public class GoogleCalendarNotConfiguredException extends RuntimeException {

    public GoogleCalendarNotConfiguredException() {
        super("Google Calendar integration is not configured on this server");
    }
}
