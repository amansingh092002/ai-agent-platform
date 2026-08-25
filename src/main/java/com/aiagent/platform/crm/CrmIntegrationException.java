package com.aiagent.platform.crm;

/**
 * A normalized, safe-to-display failure talking to an external CRM -- mirrors {@code
 * GoogleCalendarIntegrationException} exactly. {@link #getMessage()} is always end-user-safe
 * (never the provider's raw response body, headers, or any token).
 */
public class CrmIntegrationException extends RuntimeException {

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

    public CrmIntegrationException(Category category, String safeMessage) {
        super(safeMessage);
        this.category = category;
    }

    public CrmIntegrationException(Category category, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.category = category;
    }

    public Category getCategory() {
        return category;
    }
}
