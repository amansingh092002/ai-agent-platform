package com.aiagent.platform.organization.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record OrganizationResponse(
        UUID id,
        String name,
        String slug,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
