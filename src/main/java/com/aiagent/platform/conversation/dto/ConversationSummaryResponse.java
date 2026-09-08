package com.aiagent.platform.conversation.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record ConversationSummaryResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        String visitorId,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        /** Phase R1: lets a Client-mode conversation list show which channel a customer used instead of a raw id. Already on {@code Conversation}; simply not surfaced here before. */
        String channel,
        /** Phase R1: the linked Customer 360 record, if this conversation has one -- null for an anonymous WEB visitor with no resolved identity. Lets the frontend link to "View customer" instead of a raw visitorId. */
        UUID customerId) {
}
