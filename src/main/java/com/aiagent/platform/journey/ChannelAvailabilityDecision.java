package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;

/** {@link ChannelEntitlementResolver}'s complete, authoritative answer for one channel -- the ONLY thing {@link JourneyExecutionRunner}'s channel-selection algorithm trusts (see section 8's "the resolver is the authoritative answer" requirement). {@code reasonCode} is safe, internal-facing text (never shown to the customer). */
public record ChannelAvailabilityDecision(ConversationChannel channel, ChannelAvailabilityAction action, String reasonCode) {

    public boolean isAvailable() {
        return action == ChannelAvailabilityAction.AVAILABLE;
    }

    public static ChannelAvailabilityDecision available(ConversationChannel channel) {
        return new ChannelAvailabilityDecision(channel, ChannelAvailabilityAction.AVAILABLE, "SOURCE_ELIGIBLE");
    }

    public static ChannelAvailabilityDecision of(ConversationChannel channel, ChannelAvailabilityAction action, String reasonCode) {
        return new ChannelAvailabilityDecision(channel, action, reasonCode);
    }
}
