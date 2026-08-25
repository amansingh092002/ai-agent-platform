package com.aiagent.platform.approval.dto;

import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.dto.ChatState;
import java.util.UUID;

/**
 * The result of approving/rejecting -- mirrors {@code ChatResponse}'s three-state shape exactly
 * ({@link ChatState#COMPLETED} carries {@code message}; {@link ChatState#APPROVAL_REQUIRED}
 * carries {@code chainedApprovalId} + {@code safeMessage} when the resumed round immediately hit
 * ANOTHER {@code REQUIRE_APPROVAL} tool call; {@link ChatState#FAILED} carries only {@code
 * safeMessage}) so a dashboard admin sees the conversation's actual continuation, not just
 * "approved."
 */
public record ApprovalActionResponse(UUID approvalId, ChatState state, ChatMessageResponse message, UUID chainedApprovalId, String safeMessage) {
}
