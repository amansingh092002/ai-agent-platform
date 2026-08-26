package com.aiagent.platform.analytics.dto;

import java.util.List;

/**
 * Section 22's "where is the AI being limited by policy?" -- read directly from the EXISTING
 * {@code ApprovalRequest}/{@code AgentTraceStep} (GUARDRAIL step) tables, never a duplicated
 * outcome-event copy of the same fact (see {@code OutcomeAnalyticsService}'s Javadoc).
 */
public record PolicyInteractionResponse(
        long approvalsPending,
        long approvalsApproved,
        long approvalsRejected,
        long approvalsExpired,
        long approvalsExecuted,
        long approvalsFailed,
        long guardrailInteractionsBlocked,
        long guardrailInteractionsAllowed,
        List<GuardrailReasonBreakdown> topGuardrailReasons) {

    public record GuardrailReasonBreakdown(String reason, long count) {
    }
}
