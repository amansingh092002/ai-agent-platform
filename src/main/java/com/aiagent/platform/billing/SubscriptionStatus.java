package com.aiagent.platform.billing;

/**
 * This application's own controlled subscription-state vocabulary -- {@code
 * StripeWebhookService} maps Stripe's own (larger, more Stripe-specific) status strings onto this
 * closed set; a raw Stripe status is never persisted or returned to a client directly. {@link
 * #NONE} is this application's own addition (Stripe has no equivalent) for an organization that
 * has never had a subscription at all -- distinct from {@link #CANCELED}, which means one
 * existed and ended.
 */
public enum SubscriptionStatus {
    /** No Stripe subscription has ever existed for this organization (the default FREE-plan state). */
    NONE,
    TRIALING,
    ACTIVE,
    PAST_DUE,
    CANCELED,
    INCOMPLETE,
    UNPAID
}
