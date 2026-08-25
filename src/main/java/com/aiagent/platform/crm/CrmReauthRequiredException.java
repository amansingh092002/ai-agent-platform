package com.aiagent.platform.crm;

/** The connected HubSpot account's refresh token is invalid/revoked -- the connection has been marked {@code ERROR}; the organization must reconnect. Never exposes token detail. */
public class CrmReauthRequiredException extends RuntimeException {

    public CrmReauthRequiredException() {
        super("Your CRM connection needs attention. Please reconnect.");
    }
}
