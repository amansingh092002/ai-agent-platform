package com.aiagent.platform.analytics;

import com.aiagent.platform.conversation.ConversationChannel;

/** Spring Data interface projection for {@link OutcomeEventRepository#countByOutcomeTypeAndChannel}. {@link #getChannel()} is {@code null} for events whose conversation channel could not be resolved -- see {@code OutcomeEventService}'s "unknown, never guessed" rule. */
public interface OutcomeByChannelProjection {

    ConversationChannel getChannel();

    OutcomeType getOutcomeType();

    long getCount();
}
