package com.aiagent.platform.journey;

/** The closed set of answers {@link ChannelEntitlementResolver} may give -- see the phase's own explicit enumeration. Never exposed to the customer; only ever surfaced to the organization's own dashboard (see {@code JourneyActionAttempt}) or logged. */
public enum ChannelAvailabilityAction {
    AVAILABLE,
    NOT_SUBSCRIBED,
    NOT_CONNECTED,
    NOT_REACHABLE,
    OPTED_OUT,
    POLICY_BLOCKED,
    OUTSIDE_BUSINESS_HOURS,
    RATE_LIMITED,
    APPROVAL_REQUIRED,
    ERROR
}
