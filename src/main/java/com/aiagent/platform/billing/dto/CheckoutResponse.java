package com.aiagent.platform.billing.dto;

/** The frontend navigates the whole browser to {@code checkoutUrl} -- same "return a URL, never issue a redirect from an authenticated JSON API" convention as {@code ConnectGoogleCalendarResponse}/{@code ConnectHubSpotResponse}. */
public record CheckoutResponse(String checkoutUrl) {
}
