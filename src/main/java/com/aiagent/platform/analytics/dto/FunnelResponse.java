package com.aiagent.platform.analytics.dto;

/** The reusable, industry-neutral funnel (section 8/9): conversations -> leads -> qualified -> appointments booked -> appointments completed. An organization in a domain with no leads/appointments concept simply sees zeros here, never an error -- this is descriptive of whatever actually happened, not a workflow that must be followed. */
public record FunnelResponse(
        long conversations,
        long leadsCreated,
        long qualifiedLeads,
        long appointmentsBooked,
        long appointmentsCompleted) {
}
