package com.aiagent.platform.approval;

import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.dto.ChatState;
import java.util.UUID;

/** The result of {@link ApprovalService#approve}/{@link ApprovalService#reject} -- mirrors {@code ChatService.ChatResult}'s three-state shape so {@code ApprovalController} can build the exact same safe {@code ChatResponse} contract the original chat request would have produced had a human not needed to intervene. */
public record ApprovalOutcome(UUID approvalId, ChatState state, ConversationMessage message, UUID chainedApprovalId, String safeMessage) {

    public static ApprovalOutcome completed(UUID approvalId, ConversationMessage message) {
        return new ApprovalOutcome(approvalId, ChatState.COMPLETED, message, null, null);
    }

    public static ApprovalOutcome approvalRequired(UUID approvalId, UUID chainedApprovalId, String safeMessage) {
        return new ApprovalOutcome(approvalId, ChatState.APPROVAL_REQUIRED, null, chainedApprovalId, safeMessage);
    }

    public static ApprovalOutcome failed(UUID approvalId, String safeMessage) {
        return new ApprovalOutcome(approvalId, ChatState.FAILED, null, null, safeMessage);
    }
}
