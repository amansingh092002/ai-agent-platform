package com.aiagent.platform.billing;

/**
 * A normalized, safe-to-display failure talking to Stripe -- mirrors {@code
 * CrmIntegrationException}/{@code GoogleCalendarIntegrationException} exactly. {@link
 * #getMessage()} is always end-user-safe (never Stripe's raw error response, a secret key, or a
 * customer/subscription id beyond what the caller already legitimately knows).
 */
public class StripeIntegrationException extends RuntimeException {

    public enum Category {
        AUTHENTICATION_FAILED,
        INVALID_REQUEST,
        RATE_LIMITED,
        PROVIDER_UNAVAILABLE,
        UNKNOWN
    }

    private final Category category;

    public StripeIntegrationException(Category category, String safeMessage) {
        super(safeMessage);
        this.category = category;
    }

    public StripeIntegrationException(Category category, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.category = category;
    }

    public Category getCategory() {
        return category;
    }
}
