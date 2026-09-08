package com.aiagent.platform.conversation.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** {@code messages} reuses {@link ChatMessageResponse} verbatim -- the same shape the public chat endpoint already returns per turn -- rather than a second, parallel message DTO. */
public record ConversationDetailResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        String visitorId,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<ChatMessageResponse> messages,
        /** Phase R1: see {@code ConversationSummaryResponse}'s identical fields. */
        String channel,
        UUID customerId) {
}
