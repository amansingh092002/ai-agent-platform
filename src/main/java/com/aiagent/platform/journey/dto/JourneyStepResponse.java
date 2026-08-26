package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyStep;
import com.aiagent.platform.journey.JourneyStepType;
import java.util.List;
import java.util.UUID;

public record JourneyStepResponse(
        UUID id,
        int stepOrder,
        JourneyStepType stepType,
        ConversationChannel preferredChannel,
        List<ConversationChannel> fallbackChannels,
        Integer waitMinutes,
        String purpose,
        CustomerJourneyStage targetStage) {

    public static JourneyStepResponse from(JourneyStep step, List<ConversationChannel> fallbackChannels) {
        return new JourneyStepResponse(
                step.getId(), step.getStepOrder(), step.getStepType(), step.getPreferredChannel(),
                fallbackChannels, step.getWaitMinutes(), step.getPurpose(), step.getTargetStage());
    }
}
