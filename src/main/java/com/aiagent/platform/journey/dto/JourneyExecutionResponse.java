package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import java.time.LocalDateTime;
import java.util.UUID;

/** Never carries {@code stepsSnapshot} raw JSON -- internal implementation detail, not customer/dashboard-facing shape. */
public record JourneyExecutionResponse(
        UUID id,
        UUID journeyId,
        UUID customerId,
        UUID leadId,
        UUID agentId,
        ConversationChannel sourceChannel,
        ConversationChannel primaryChannel,
        CustomerJourneyStage stage,
        int currentStepOrder,
        JourneyExecutionStatus status,
        LocalDateTime nextRunAt,
        int attemptCount,
        int transitionCount,
        LocalDateTime startedAt,
        LocalDateTime expiresAt,
        String endedReason) {

    public static JourneyExecutionResponse from(JourneyExecution execution) {
        return new JourneyExecutionResponse(
                execution.getId(), execution.getJourneyId(), execution.getCustomerId(), execution.getLeadId(), execution.getAgentId(),
                execution.getSourceChannel(), execution.getPrimaryChannel(), execution.getStage(), execution.getCurrentStepOrder(),
                execution.getStatus(), execution.getNextRunAt(), execution.getAttemptCount(), execution.getTransitionCount(),
                execution.getStartedAt(), execution.getExpiresAt(), execution.getEndedReason());
    }
}
