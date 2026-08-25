package com.aiagent.platform.calendar;

/** Which external calendar system a connection is for. Only {@link #GOOGLE} exists in this phase; the column/enum exists so a future provider (e.g. Outlook) does not require a schema change. */
public enum CalendarProvider {
    GOOGLE
}
