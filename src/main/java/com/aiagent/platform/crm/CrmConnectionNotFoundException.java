package com.aiagent.platform.crm;

/** No CRM connection exists for this organization/provider, or it exists but is not currently CONNECTED. */
public class CrmConnectionNotFoundException extends RuntimeException {

    public CrmConnectionNotFoundException() {
        super("No CRM connection exists for this organization");
    }
}
