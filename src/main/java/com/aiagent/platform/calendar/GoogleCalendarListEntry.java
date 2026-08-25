package com.aiagent.platform.calendar;

/** One calendar from the connected Google account's calendar list -- exactly the safe fields the phase's spec allows returning to the frontend (id, summary, timezone, primary flag). */
public record GoogleCalendarListEntry(String id, String summary, String timeZone, boolean primary) {
}
