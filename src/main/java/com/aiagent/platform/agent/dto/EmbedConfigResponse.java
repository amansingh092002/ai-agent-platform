package com.aiagent.platform.agent.dto;

import java.util.UUID;

/**
 * The safe, minimal subset of agent configuration a future embeddable widget may need at
 * runtime. Deliberately excludes {@code systemPrompt}, {@code provider}/{@code model}, quota
 * configuration, and every other internal field -- none of those belong on the public internet.
 * Kept intentionally minimal: this phase only prepares the backend for the widget (see the
 * "Client Dashboard" phase spec, section 9); it does not build the widget itself.
 */
public record EmbedConfigResponse(UUID agentId, boolean enabled) {
}
