package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;

/** One candidate's fully-scored breakdown -- exposed on the Journey Execution detail page (section 42) as "fallbacks considered, why each was skipped." */
public record SmartChannelScore(ConversationChannel channel, double score, String explanation) {
}
