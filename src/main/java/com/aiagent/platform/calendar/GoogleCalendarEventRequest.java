package com.aiagent.platform.calendar;

import java.time.Instant;

/**
 * The minimal, safe field set for a Google Calendar event -- see the phase's own explicit list of
 * what must NEVER be included (system prompt, JWT, API keys, refresh tokens, internal secrets, or
 * unnecessary tenant internals). {@code attendeeEmail} is only ever set when the customer
 * explicitly provided one for this booking.
 */
public record GoogleCalendarEventRequest(
        String title, String description, Instant startTime, Instant endTime, String timezone, String attendeeEmail) {
}
