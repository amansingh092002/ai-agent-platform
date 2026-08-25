package com.aiagent.platform.crm;

/** Thrown the first time HubSpot integration is actually used (never at application startup) with no {@code HUBSPOT_CLIENT_ID}/{@code HUBSPOT_CLIENT_SECRET}/{@code HUBSPOT_REDIRECT_URI} configured. */
public class CrmNotConfiguredException extends RuntimeException {

    public CrmNotConfiguredException() {
        super("CRM integration is not configured on this server");
    }
}
