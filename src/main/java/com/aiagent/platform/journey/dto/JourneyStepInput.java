package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.ActionHint;
import com.aiagent.platform.journey.ChannelSelectionMode;
import com.aiagent.platform.journey.ConditionField;
import com.aiagent.platform.journey.ConditionOperator;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyStepType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * {@code onTrueStepIndex}/{@code onFalseStepIndex} are 0-based indices into THIS SAME request's
 * {@code steps} list -- never a step id, since {@code CustomerJourneyService#saveSteps} assigns a
 * brand new id to every step on every save (see that method's Javadoc), so no id from a prior save
 * could ever be valid to reference in a new request. Both {@code null} unless {@code stepType ==
 * CONDITION} and {@code conditionField} is set -- see {@code CustomerJourneyService#validateSteps}
 * for the full save-time validation this DTO's shape enables.
 */
public record JourneyStepInput(
        @NotNull JourneyStepType stepType,
        ConversationChannel preferredChannel,
        List<ConversationChannel> fallbackChannels,
        Integer waitMinutes,
        @Size(max = 1000) String purpose,
        CustomerJourneyStage targetStage,
        ConditionField conditionField,
        ConditionOperator conditionOperator,
        @Size(max = 500) String conditionValue,
        Integer onTrueStepIndex,
        Integer onFalseStepIndex,
        ChannelSelectionMode channelSelectionMode,
        ActionHint actionHint) {
}
