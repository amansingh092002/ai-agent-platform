package com.aiagent.platform.calendar.dto;

import com.aiagent.platform.calendar.GoogleCalendarListEntry;

public record GoogleCalendarListItemResponse(String id, String summary, String timezone, boolean primary) {

    public static GoogleCalendarListItemResponse from(GoogleCalendarListEntry entry) {
        return new GoogleCalendarListItemResponse(entry.id(), entry.summary(), entry.timeZone(), entry.primary());
    }
}
