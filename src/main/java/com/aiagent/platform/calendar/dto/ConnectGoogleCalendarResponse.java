package com.aiagent.platform.calendar.dto;

/** The frontend navigates the browser to {@code authorizationUrl} itself -- this endpoint is called via an authenticated API request (which a raw browser redirect could never carry a JWT for), so it returns the URL rather than issuing an HTTP redirect directly. */
public record ConnectGoogleCalendarResponse(String authorizationUrl) {
}
