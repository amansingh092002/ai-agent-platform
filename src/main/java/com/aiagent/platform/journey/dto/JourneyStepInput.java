package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyStepType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record JourneyStepInput(
        @NotNull JourneyStepType stepType,
        ConversationChannel preferredChannel,
        List<ConversationChannel> fallbackChannels,
        Integer waitMinutes,
        @Size(max = 1000) String purpose,
        CustomerJourneyStage targetStage) {
}
