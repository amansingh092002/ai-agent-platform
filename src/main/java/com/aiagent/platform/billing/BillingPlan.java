package com.aiagent.platform.billing;

/**
 * The controlled, closed set of commercial plans -- never an arbitrary client-supplied string.
 * {@link #FREE} is the default for every organization that has never completed a Stripe checkout
 * (including one whose paid subscription was later canceled -- see {@code BillingService}'s
 * downgrade behavior). Ordered from least to most capable so {@code PlanLimits} lookups and any
 * future "is this an upgrade" comparison can use ordinal order if ever needed; nothing in this
 * phase currently relies on that ordering.
 */
public enum BillingPlan {
    FREE,
    STARTER,
    PRO,
    BUSINESS
}
