package com.aiagent.platform.customer360.dto;

import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The Customer 360 view (section 47) -- aggregates existing information (channel identities,
 * leads, journey executions), never duplicates it. Conversations/appointments are surfaced
 * separately via {@code Customer360Service#getTimeline} (Phase Q1's unified activity timeline,
 * paginated) rather than embedded here, to keep this profile response a fixed, small shape.
 */
public record CustomerProfileResponse(
        UUID id,
        String displayName,
        List<CustomerChannelIdentityResponse> channels,
        List<LeadSummaryResponse> leads,
        List<JourneyExecutionResponse> journeyExecutions,
        LocalDateTime createdAt) {

    public static CustomerProfileResponse of(
            Customer customer, List<CustomerChannelIdentityResponse> channels, List<LeadSummaryResponse> leads, List<JourneyExecutionResponse> executions) {
        return new CustomerProfileResponse(customer.getId(), customer.getDisplayName(), channels, leads, executions, customer.getCreatedAt());
    }
}
