package com.aiagent.platform.customer360.dto;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;

/** {@code externalIdentity} is a phone number/IGSID/visitor token -- shown only to the organization's own authenticated dashboard (never to the customer, never to another tenant). */
public record CustomerChannelIdentityResponse(ConversationChannel channel, String externalIdentity, boolean verified, boolean reachable, boolean optedOut) {

    public static CustomerChannelIdentityResponse from(CustomerChannelIdentity identity) {
        return new CustomerChannelIdentityResponse(
                identity.getChannel(), identity.getExternalIdentity(), identity.isVerified(), identity.isReachable(), identity.isOptedOut());
    }
}
