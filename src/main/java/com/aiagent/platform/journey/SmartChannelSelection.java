package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import java.util.List;

/**
 * {@link SmartChannelSelector}'s result -- the winning channel, a human-readable explanation for
 * {@code JourneyActionAttempt#selectionReason}, and every candidate's score so the Journey
 * Execution detail page can show "fallbacks considered, why each was skipped" (section 42).
 */
public record SmartChannelSelection(ConversationChannel selectedChannel, String reason, List<SmartChannelScore> allScores) {
}
