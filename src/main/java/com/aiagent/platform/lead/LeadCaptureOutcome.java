package com.aiagent.platform.lead;

/** {@code isNewLead=false} means an existing lead (same organization + email, or same organization + phone) was found and updated rather than duplicated -- see {@link LeadService#captureLead}. */
public record LeadCaptureOutcome(Lead lead, boolean isNewLead) {
}
