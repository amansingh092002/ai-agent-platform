package com.aiagent.platform.calendar.dto;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;

/** Never carries a token of any kind -- see {@code OrganizationCalendarConnection}'s Javadoc for why. {@code externalAccountId} is the connected Google account's email, safe to display as "Connected as ___". */
public record CalendarConnectionResponse(
        CalendarConnectionStatus status,
        String externalAccountId,
        String selectedCalendarId,
        String selectedCalendarSummary,
        String selectedCalendarTimezone) {

    public static CalendarConnectionResponse notConnected() {
        return new CalendarConnectionResponse(CalendarConnectionStatus.NOT_CONNECTED, null, null, null, null);
    }

    public static CalendarConnectionResponse from(OrganizationCalendarConnection connection) {
        return new CalendarConnectionResponse(
                connection.getStatus(),
                connection.getExternalAccountId(),
                connection.getSelectedCalendarId(),
                connection.getSelectedCalendarSummary(),
                connection.getSelectedCalendarTimezone());
    }
}
