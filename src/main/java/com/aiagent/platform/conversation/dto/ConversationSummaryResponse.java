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
        LocalDateTime updatedAt) {
}
