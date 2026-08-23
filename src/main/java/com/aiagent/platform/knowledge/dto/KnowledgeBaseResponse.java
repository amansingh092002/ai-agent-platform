package com.aiagent.platform.knowledge.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record KnowledgeBaseResponse(
        UUID id, UUID organizationId, String name, String description, LocalDateTime createdAt, LocalDateTime updatedAt) {
}
