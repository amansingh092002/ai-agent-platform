package com.aiagent.platform.whatsapp;

/** Meta's Embedded Signup token exchange result -- a long-lived System User access token, no refresh token (WhatsApp Cloud API system-user tokens are not short-lived the way Google/HubSpot's OAuth access tokens are, so there is no refresh flow to build here). */
public record WhatsAppTokenResponse(String accessToken) {
}
