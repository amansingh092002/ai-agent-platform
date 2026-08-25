package com.aiagent.platform.whatsapp;

import java.util.UUID;

/** The server-resolved tenant + agent a WhatsApp message routes to -- see {@code ChannelAgentRouter}. Never derived from anything the customer's message content could influence. */
public record ChannelRoutingResult(UUID organizationId, UUID agentId, OrganizationWhatsAppConnection connection) {
}
