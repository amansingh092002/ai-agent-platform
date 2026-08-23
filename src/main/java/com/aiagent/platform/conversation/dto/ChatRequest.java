package com.aiagent.platform.conversation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** {@code conversationId} is optional -- absent starts a new conversation. No visitor identifier is accepted from the client; the server generates one internally for a new conversation, and {@code conversationId} is the sole client-facing continuity handle thereafter. */
public record ChatRequest(UUID conversationId, @NotBlank @Size(max = 10_000) String message) {
}
