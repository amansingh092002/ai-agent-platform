package com.aiagent.platform.conversation.dto;

import java.util.UUID;

public record ChatResponse(UUID conversationId, ChatMessageResponse message) {
}
