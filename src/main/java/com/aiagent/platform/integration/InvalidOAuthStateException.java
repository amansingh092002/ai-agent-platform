package com.aiagent.platform.integration;

/** The OAuth callback's {@code state} parameter did not resolve to a valid, unexpired, unused {@link OAuthState} -- covers "never existed," "expired," and "already consumed (replayed)" alike, deliberately without distinguishing which to the caller (that distinction is only useful in logs). Shared by every OAuth-based integration in this application (Google Calendar, HubSpot, ...). */
public class InvalidOAuthStateException extends RuntimeException {

    public InvalidOAuthStateException() {
        super("This connection request is invalid or has expired. Please try connecting again.");
    }
}
