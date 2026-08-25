package com.aiagent.platform.crm;

/** Only {@link #HUBSPOT} is implemented in this phase (Salesforce and other connectors are explicitly out of scope) -- kept as its own enum, not a hardcoded literal, so a future provider does not require a schema change. */
public enum CrmProviderType {
    HUBSPOT
}
