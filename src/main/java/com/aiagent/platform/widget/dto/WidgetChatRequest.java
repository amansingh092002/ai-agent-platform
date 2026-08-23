package com.aiagent.platform.widget.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Identical shape to {@code com.aiagent.platform.conversation.dto.ChatRequest} -- kept as its
 * own type only because it lives in a different public URL path ({@code
 * /api/public/widgets/{publicId}/chat} vs {@code /api/public/agents/{agentId}/chat}), not
 * because the widget chat flow behaves any differently. No visitor identifier is accepted from
 * the client here either: {@code conversationId} remains the sole client-facing continuity
 * handle, exactly as {@code ChatRequest} documents.
 */
public record WidgetChatRequest(UUID conversationId, @NotBlank @Size(max = 10_000) String message) {
}
