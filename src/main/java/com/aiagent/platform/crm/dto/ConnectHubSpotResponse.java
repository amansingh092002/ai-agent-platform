package com.aiagent.platform.crm.dto;

/** The frontend navigates the browser to {@code authorizationUrl} itself -- see {@code ConnectGoogleCalendarResponse}'s identical Javadoc for why this endpoint returns a URL rather than issuing an HTTP redirect directly. */
public record ConnectHubSpotResponse(String authorizationUrl) {
}
