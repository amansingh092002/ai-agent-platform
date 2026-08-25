package com.aiagent.platform.approval.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Detail-view shape -- includes the (already-redacted, see {@code ApprovalService}) raw arguments/execution result for an authenticated, permission-checked org member; still never anything beyond what this organization's own agent/tool call actually contained. */
public record ApprovalDetailResponse(
        UUID id,
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        String toolName,
        String riskLevel,
        String status,
        String argumentsSummary,
        String requestedArgumentsJson,
        LocalDateTime requestedAt,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        String rejectionReason,
        String executionResultJson,
        LocalDateTime executedAt,
        LocalDateTime expiresAt) {
}
