package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.ChannelAvailabilityAction;
import com.aiagent.platform.journey.JourneyActionAttempt;
import com.aiagent.platform.journey.JourneyActionOutcome;
import java.time.LocalDateTime;
import java.util.UUID;

public record JourneyActionAttemptResponse(
        UUID id,
        UUID stepId,
        int attemptNumber,
        ConversationChannel requestedChannel,
        ConversationChannel selectedChannel,
        ChannelAvailabilityAction decision,
        String reasonCode,
        boolean fallbackAttempted,
        JourneyActionOutcome outcome,
        String selectionReason,
        LocalDateTime createdAt) {

    public static JourneyActionAttemptResponse from(JourneyActionAttempt attempt) {
        return new JourneyActionAttemptResponse(
                attempt.getId(), attempt.getStepId(), attempt.getAttemptNumber(), attempt.getRequestedChannel(), attempt.getSelectedChannel(),
                attempt.getDecision(), attempt.getReasonCode(), attempt.isFallbackAttempted(), attempt.getOutcome(), attempt.getSelectionReason(),
                attempt.getCreatedAt());
    }
}
