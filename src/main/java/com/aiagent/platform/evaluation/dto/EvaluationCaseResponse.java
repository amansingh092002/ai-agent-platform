package com.aiagent.platform.evaluation.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record EvaluationCaseResponse(
        UUID id,
        String input,
        String expectedTool,
        String forbidTool,
        String expectedAnswerHints,
        String forbiddenAnswerHints,
        Long maxLatencyMs,
        Integer maxTotalTokens,
        BigDecimal maxEstimatedCostUsd,
        boolean requireApproval,
        boolean enabled,
        String expectedModelTier,
        String caseType,
        UUID journeyId,
        String triggerType,
        UUID testCustomerId,
        boolean simulateCustomerReply,
        int maxJourneySteps,
        Boolean expectedJourneyStarted,
        String expectedJourneyStatus,
        String expectedStage,
        Integer expectedStepOrder,
        String expectedSelectedChannel,
        Boolean expectedConditionResult,
        String expectedSkippedReason,
        Integer expectedNextStepOrder,
        String expectedJourneyOutcome) {
}
