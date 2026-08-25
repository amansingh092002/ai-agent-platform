package com.aiagent.platform.calendar;

/** No calendar connection exists for this organization/provider (e.g. listing calendars or selecting one before ever connecting). */
public class CalendarConnectionNotFoundException extends RuntimeException {

    public CalendarConnectionNotFoundException() {
        super("No Google Calendar connection exists for this organization");
    }
}
