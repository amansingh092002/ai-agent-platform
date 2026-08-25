package com.aiagent.platform.crm;

/** The safe, minimal result of a HubSpot contact create/update/find call -- just the external object id this application needs to remember (see {@code LeadExternalMapping}). */
public record HubSpotContactResult(String contactId) {
}
