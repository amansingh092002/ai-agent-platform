package com.aiagent.platform.billing;

/** The processing state of one recorded {@link StripeWebhookEvent}. */
public enum WebhookEventStatus {
    RECEIVED,
    PROCESSED,
    FAILED
}
