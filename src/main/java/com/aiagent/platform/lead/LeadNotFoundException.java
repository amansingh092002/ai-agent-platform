package com.aiagent.platform.lead;

/** Thrown when a lead doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design. */
public class LeadNotFoundException extends RuntimeException {

    public LeadNotFoundException() {
        super("Lead not found");
    }
}
