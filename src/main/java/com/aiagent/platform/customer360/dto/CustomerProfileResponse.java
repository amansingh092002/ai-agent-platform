package com.aiagent.platform.customer360.dto;

import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The Customer 360 view (section 47) -- aggregates existing information (channel identities,
 * leads, journey executions), never duplicates it. Conversations/appointments are intentionally
 * not embedded in V1 (a documented scope trim, not an oversight -- see the phase report):
 * {@code Conversation} has no {@code customerId} column, so listing "every conversation for this
 * customer" would require joining through every channel identity's own conversation-lookup path
 * per channel, which was deferred to keep this phase's scope bounded.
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
