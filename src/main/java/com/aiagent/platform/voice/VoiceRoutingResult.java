package com.aiagent.platform.voice;

import java.util.UUID;

/** The server-resolved tenant + agent an inbound call routes to -- see {@code VoiceChannelRouter}. Never derived from anything the caller's spoken content could influence. */
public record VoiceRoutingResult(UUID organizationId, UUID agentId, OrganizationVoiceConnection connection) {
}
