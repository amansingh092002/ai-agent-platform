package com.aiagent.platform.billing.dto;

/** The frontend navigates the whole browser to {@code portalUrl} -- Stripe's own hosted billing portal UI is never rebuilt here. */
public record PortalResponse(String portalUrl) {
}
