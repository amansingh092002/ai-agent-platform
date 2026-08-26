package com.aiagent.platform.conversation;

/** Spring Data interface projection for {@link ConversationRepository#countByChannel}. */
public interface ConversationChannelCountProjection {

    ConversationChannel getChannel();

    long getCount();
}
