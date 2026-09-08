package com.aiagent.platform.admin.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record ClientDetailResponse(
        UUID organizationId,
        String businessName,
        String slug,
        String organizationStatus,
        String invitationEmail,
        String invitationStatus,
        LocalDateTime invitedAt,
        String plan,
        long agentCount,
        boolean whatsappConnected,
        boolean instagramConnected,
        boolean voiceConnected) {
}
