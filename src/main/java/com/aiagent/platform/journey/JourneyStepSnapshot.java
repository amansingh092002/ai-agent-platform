package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import java.util.List;
import java.util.UUID;

/**
 * A plain, Jackson-serializable copy of one {@link JourneyStep} -- the unit {@link
 * JourneyExecution#getStepsSnapshot()} stores a JSON array of. Deliberately a separate type from
 * the JPA entity: serializing {@link JourneyStep} directly would round-trip Hibernate proxy/lazy
 * state that has nothing to do with what a frozen execution needs to remember (section 59).
 */
public record JourneyStepSnapshot(
        UUID id,
        int stepOrder,
        JourneyStepType stepType,
        ConversationChannel preferredChannel,
        List<ConversationChannel> fallbackChannels,
        Integer waitMinutes,
        String purpose,
        CustomerJourneyStage targetStage) {
}
