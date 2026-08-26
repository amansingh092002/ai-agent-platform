package com.aiagent.platform.instagram;

/** Mirrors {@code WhatsAppIntegrationException}/{@code GoogleCalendarIntegrationException} exactly -- a safe, normalized message and category, never Meta's raw response body/headers. */
public class InstagramIntegrationException extends RuntimeException {

    public enum Category {
        AUTHORIZATION_FAILED,
        NOT_FOUND,
        PERMISSION_DENIED,
        RATE_LIMITED,
        PROVIDER_UNAVAILABLE,
        TIMEOUT,
        MALFORMED_RESPONSE,
        UNKNOWN
    }

    private final Category category;

    public InstagramIntegrationException(Category category, String safeMessage) {
        super(safeMessage);
        this.category = category;
    }

    public InstagramIntegrationException(Category category, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.category = category;
    }

    public Category getCategory() {
        return category;
    }
}
