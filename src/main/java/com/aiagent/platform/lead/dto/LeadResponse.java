package com.aiagent.platform.lead.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record LeadResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        String name,
        String email,
        String phone,
        String company,
        String requirement,
        String source,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
