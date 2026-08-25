package com.aiagent.platform.conversation;

import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.dto.ChatResponse;

/** Shared by {@link ChatController} and {@code PublicWidgetService} so the {@code ChatService.ChatResult -> ChatResponse} translation exists in exactly one place. */
public final class ChatResponseMapper {

    private ChatResponseMapper() {
    }

    public static ChatResponse toResponse(ChatService.ChatResult result) {
        return switch (result.state()) {
            case COMPLETED -> {
                ConversationMessage assistantMessage = result.assistantMessage();
                yield ChatResponse.completed(
                        result.conversationId(),
                        new ChatMessageResponse(
                                assistantMessage.getId(),
                                assistantMessage.getRole().name(),
                                assistantMessage.getContent(),
                                assistantMessage.getCreatedAt()));
            }
            case APPROVAL_REQUIRED -> ChatResponse.approvalRequired(result.conversationId(), result.approvalId(), result.safeMessage());
            case FAILED -> ChatResponse.failed(result.conversationId(), result.safeMessage());
        };
    }
}
