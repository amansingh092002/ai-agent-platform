package com.aiagent.platform.evaluation.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.evaluation.EvaluationCaseType;
import com.aiagent.platform.journey.ChannelAvailabilityAction;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.router.ModelTier;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code caseType} defaults to {@code CHAT} when {@code null} (see {@code EvaluationCase}'s own
 * column default) -- every field from {@code journeyId} onward is {@code JOURNEY}-only and ignored
 * for a {@code CHAT} case, matching {@code EvaluationCase}'s own Javadoc. {@code
 * simulateCustomerReply} is boxed ({@code Boolean}, not {@code boolean}) specifically so an older
 * client that never sends it still deserializes cleanly (a missing primitive field fails Jackson's
 * record deserialization outright, unlike a missing boxed/nullable one) -- defaults to {@code
 * false} in {@code EvaluationController#addCase}.
 */
public record CreateEvaluationCaseRequest(
        @NotBlank @Size(max = 4000) String input,
        String expectedTool,
        String forbidTool,
        String expectedAnswerHints,
        String forbiddenAnswerHints,
        Long maxLatencyMs,
        Integer maxTotalTokens,
        BigDecimal maxEstimatedCostUsd,
        boolean requireApproval,
        ModelTier expectedModelTier,
        EvaluationCaseType caseType,
        UUID journeyId,
        JourneyTriggerType triggerType,
        UUID testCustomerId,
        Boolean simulateCustomerReply,
        Integer maxJourneySteps,
        Boolean expectedJourneyStarted,
        JourneyExecutionStatus expectedJourneyStatus,
        CustomerJourneyStage expectedStage,
        Integer expectedStepOrder,
        ConversationChannel expectedSelectedChannel,
        Boolean expectedConditionResult,
        ChannelAvailabilityAction expectedSkippedReason,
        Integer expectedNextStepOrder,
        String expectedJourneyOutcome) {
}
