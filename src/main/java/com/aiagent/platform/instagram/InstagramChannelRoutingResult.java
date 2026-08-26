package com.aiagent.platform.instagram;

import java.util.UUID;

/** The server-resolved tenant + agent an Instagram message routes to -- see {@code InstagramChannelAgentRouter}. Never derived from anything the customer's message content could influence. */
public record InstagramChannelRoutingResult(UUID organizationId, UUID agentId, OrganizationInstagramConnection connection) {
}
