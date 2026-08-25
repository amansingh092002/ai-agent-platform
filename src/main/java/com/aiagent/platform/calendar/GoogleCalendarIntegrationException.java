package com.aiagent.platform.calendar;

/**
 * A normalized, safe-to-display failure talking to Google Calendar -- {@link #getMessage()} is
 * always end-user-safe (never Google's raw response body, headers, or any token). {@link
 * #category} lets {@code GlobalExceptionHandler}/callers distinguish "the caller did something
 * wrong" (e.g. calendar not found/not accessible) from "try again later" (rate limited/
 * unavailable/timeout) without parsing the message text.
 */
public class GoogleCalendarIntegrationException extends RuntimeException {

    public enum Category {
        AUTHORIZATION_FAILED,
        CALENDAR_NOT_FOUND,
        PERMISSION_DENIED,
        RATE_LIMITED,
        PROVIDER_UNAVAILABLE,
        TIMEOUT,
        MALFORMED_RESPONSE,
        UNKNOWN
    }

    private final Category category;

    public GoogleCalendarIntegrationException(Category category, String safeMessage) {
        super(safeMessage);
        this.category = category;
    }

    public GoogleCalendarIntegrationException(Category category, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.category = category;
    }

    public Category getCategory() {
        return category;
    }
}
