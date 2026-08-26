package com.aiagent.platform.instagram.dto;

/** The Meta authorization URL the dashboard frontend must redirect the browser to -- {@code authorizationUrl} carries the server-generated, single-use {@code state} value (see {@code InstagramOAuthService#initiateConnection}), never anything the frontend itself constructs. */
public record InitiateInstagramConnectionResponse(String authorizationUrl) {
}
