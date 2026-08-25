package com.aiagent.platform.calendar;

/** The calendar id a caller tried to select is not actually accessible through the connected Google account -- see {@code GoogleOAuthService#selectCalendar}'s server-side verification. */
public class CalendarNotAccessibleException extends RuntimeException {

    public CalendarNotAccessibleException() {
        super("That calendar is not accessible through your connected Google account");
    }
}
