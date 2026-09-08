package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import java.util.List;
import java.util.UUID;

/**
 * A plain, Jackson-serializable copy of one {@link JourneyStep} -- the unit {@link
 * JourneyExecution#getStepsSnapshot()} stores a JSON array of. Deliberately a separate type from
 * the JPA entity: serializing {@link JourneyStep} directly would round-trip Hibernate proxy/lazy
 * state that has nothing to do with what a frozen execution needs to remember (section 59).
 *
 * <p>{@code onTrueStepId}/{@code onFalseStepId} reference another step's {@code id} WITHIN THIS
 * SAME frozen list -- validated at journey-save time (see {@code CustomerJourneyService}), so a
 * running execution's condition graph can never become inconsistent even if the live journey is
 * edited afterward (section 22's versioning guarantee, extended to branching).
 */
public record JourneyStepSnapshot(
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
        UUID onFalseStepId,
        ChannelSelectionMode channelSelectionMode,
        ActionHint actionHint) {

    public static JourneyStepSnapshot from(JourneyStep step, List<ConversationChannel> fallbackChannels) {
        return new JourneyStepSnapshot(
                step.getId(), step.getStepOrder(), step.getStepType(), step.getPreferredChannel(), fallbackChannels,
                step.getWaitMinutes(), step.getPurpose(), step.getTargetStage(), step.getConditionField(), step.getConditionOperator(),
                step.getConditionValue(), step.getOnTrueStepId(), step.getOnFalseStepId(), step.getChannelSelectionMode(), step.getActionHint());
    }
}
