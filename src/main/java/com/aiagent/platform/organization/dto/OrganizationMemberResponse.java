package com.aiagent.platform.organization.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record OrganizationMemberResponse(
        UUID id,
        UUID organizationId,
        Long userId,
        UUID roleId,
        String roleName,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
