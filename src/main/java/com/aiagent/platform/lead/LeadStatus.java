package com.aiagent.platform.lead;

/** Deliberately minimal -- this is lead-capture foundation, not a full CRM pipeline. */
public enum LeadStatus {
    NEW,
    CONTACTED,
    QUALIFIED,
    CONVERTED,
    LOST
}
