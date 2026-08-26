package com.aiagent.platform.conversation;

import java.util.UUID;

/** Spring Data interface projection for {@link ConversationRepository#countByAgent}. */
public interface ConversationAgentCountProjection {

    UUID getAgentId();

    long getCount();
}
