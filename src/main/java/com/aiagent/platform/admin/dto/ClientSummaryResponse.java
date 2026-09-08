package com.aiagent.platform.admin.dto;

import java.util.UUID;

public record ClientSummaryResponse(
        UUID organizationId,
        String businessName,
        String organizationStatus,
        String invitationEmail,
        String invitationStatus,
        String plan,
        long agentCount) {
}
