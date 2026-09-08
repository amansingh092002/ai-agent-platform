package com.aiagent.platform.journey.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.ActionHint;
import com.aiagent.platform.journey.ChannelSelectionMode;
import com.aiagent.platform.journey.ConditionField;
import com.aiagent.platform.journey.ConditionOperator;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyStep;
import com.aiagent.platform.journey.JourneyStepType;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code onTrueStepId}/{@code onFalseStepId} are the resolved, persisted branch targets (useful
 * for debugging/inspection); {@code onTrueStepIndex}/{@code onFalseStepIndex} are recomputed
 * 0-based positions within THIS response's own {@code steps} list -- the shape the frontend editor
 * actually needs when reloading a journey to re-populate {@code JourneyStepInput}'s identically-
 * named index fields (step ids are never stable across saves, see that DTO's Javadoc).
 */
public record JourneyStepResponse(
        UUID id,
        int stepOrder,
        JourneyStepType stepType,
        ConversationChannel preferredChannel,
        List<ConversationChannel> fallbackChannels,
        Integer waitMinutes,
        String purpose,
        CustomerJourneyStage targetStage,
        ConditionField conditionField,
        ConditionOperator conditionOperator,
        String conditionValue,
        UUID onTrueStepId,
        Integer onTrueStepIndex,
        UUID onFalseStepId,
        Integer onFalseStepIndex,
        ChannelSelectionMode channelSelectionMode,
        ActionHint actionHint) {

    public static JourneyStepResponse from(JourneyStep step, List<ConversationChannel> fallbackChannels, Map<UUID, Integer> stepOrderById) {
        return new JourneyStepResponse(
                step.getId(),
                step.getStepOrder(),
                step.getStepType(),
                step.getPreferredChannel(),
                fallbackChannels,
                step.getWaitMinutes(),
                step.getPurpose(),
                step.getTargetStage(),
                step.getConditionField(),
                step.getConditionOperator(),
                step.getConditionValue(),
                step.getOnTrueStepId(),
                stepOrderById.get(step.getOnTrueStepId()),
                step.getOnFalseStepId(),
                stepOrderById.get(step.getOnFalseStepId()),
                step.getChannelSelectionMode(),
                step.getActionHint());
    }
}
