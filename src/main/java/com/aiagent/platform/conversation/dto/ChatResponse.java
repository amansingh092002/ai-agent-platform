package com.aiagent.platform.conversation.dto;

import java.util.UUID;

/**
 * {@code state} tells the caller which of the three shapes this actually is -- never overload
 * {@code message} to double as an approval-pending signal:
 * <ul>
 *   <li>{@link ChatState#COMPLETED}: {@code message} is set, {@code approvalId}/{@code safeMessage} are {@code null}.
 *   <li>{@link ChatState#APPROVAL_REQUIRED}: {@code approvalId} + {@code safeMessage} are set, {@code message} is {@code null} -- neither the tool name nor its arguments are ever included here, matching the phase's "never return sensitive tool arguments" requirement. Both the authenticated dashboard chat and the public widget get exactly this same safe shape; a dashboard UI wanting more detail must separately call the approvals API (permission-checked there).
 *   <li>{@link ChatState#FAILED}: only {@code safeMessage} is set -- reached only from {@code ApprovalService} when a resume's revalidation fails after a human already approved (e.g. the tool was disabled in the meantime), never from ordinary chat (real failures there still throw and map to an HTTP error status, unchanged from Phase C/D).
 * </ul>
 */
public record ChatResponse(UUID conversationId, ChatState state, ChatMessageResponse message, UUID approvalId, String safeMessage) {

    public static ChatResponse completed(UUID conversationId, ChatMessageResponse message) {
        return new ChatResponse(conversationId, ChatState.COMPLETED, message, null, null);
    }

    public static ChatResponse approvalRequired(UUID conversationId, UUID approvalId, String safeMessage) {
        return new ChatResponse(conversationId, ChatState.APPROVAL_REQUIRED, null, approvalId, safeMessage);
    }

    public static ChatResponse failed(UUID conversationId, String safeMessage) {
        return new ChatResponse(conversationId, ChatState.FAILED, null, null, safeMessage);
    }
}
