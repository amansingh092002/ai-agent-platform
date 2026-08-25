package com.aiagent.platform.approval.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** List-view shape -- deliberately omits raw tool arguments (see {@code ApprovalDetailResponse}) in favor of {@code argumentsSummary}, a safe, generic human-readable rendering. */
public record ApprovalSummaryResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        String toolName,
        String riskLevel,
        String status,
        String argumentsSummary,
        LocalDateTime requestedAt,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        LocalDateTime expiresAt) {
}
