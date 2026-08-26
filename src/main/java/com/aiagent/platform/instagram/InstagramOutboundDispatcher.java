package com.aiagent.platform.instagram;

import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The one place that knows how to push a final chat response out over Instagram for an arbitrary
 * {@link Conversation} -- used by both {@code InstagramChatService} (the initial synchronous
 * reply) and {@code ApprovalService} (the asynchronous reply sent after a human approves/rejects
 * a paused tool call, long after the original webhook request/response cycle ended). Mirrors
 * {@code WhatsAppOutboundDispatcher} exactly -- centralizing this here means {@code
 * ApprovalService} does not need its own Instagram-specific knowledge beyond "is this
 * conversation's channel Instagram."
 *
 * <p>A no-op for a non-Instagram conversation, and best-effort (never throws) for an Instagram
 * one -- a failed outbound delivery must never fail the approval/chat flow that produced the
 * response in the first place.
 */
@Component
public class InstagramOutboundDispatcher {

    private static final Logger log = LoggerFactory.getLogger(InstagramOutboundDispatcher.class);

    private final OrganizationInstagramConnectionRepository connectionRepository;
    private final InstagramProvider instagramProvider;

    public InstagramOutboundDispatcher(OrganizationInstagramConnectionRepository connectionRepository, InstagramProvider instagramProvider) {
        this.connectionRepository = connectionRepository;
        this.instagramProvider = instagramProvider;
    }

    public void dispatchFinalResponse(Conversation conversation, String text) {
        if (conversation.getChannel() != ConversationChannel.INSTAGRAM || text == null || text.isBlank()) {
            return;
        }
        try {
            Optional<OrganizationInstagramConnection> connection = connectionRepository.findByOrganizationId(conversation.getOrganizationId());
            if (connection.isEmpty() || connection.get().getStatus() != InstagramConnectionStatus.CONNECTED) {
                log.warn("Could not dispatch Instagram response: no active connection organizationId={}", conversation.getOrganizationId());
                return;
            }
            String externalUserId = extractExternalUserId(conversation.getVisitorId());
            if (externalUserId == null) {
                log.warn("Could not dispatch Instagram response: conversationId={} has no Instagram-derived visitorId", conversation.getId());
                return;
            }
            InstagramSendResult result = instagramProvider.sendTextMessage(connection.get(), externalUserId, text);
            if (!result.success()) {
                log.warn("Instagram response dispatch failed organizationId={} reason={}", conversation.getOrganizationId(), result.safeFailureReason());
            }
        } catch (RuntimeException ex) {
            log.error("Unexpected failure dispatching Instagram response conversationId={}", conversation.getId(), ex);
        }
    }

    private String extractExternalUserId(String visitorId) {
        if (visitorId == null || !visitorId.startsWith(InstagramChatService.INSTAGRAM_VISITOR_ID_PREFIX)) {
            return null;
        }
        return visitorId.substring(InstagramChatService.INSTAGRAM_VISITOR_ID_PREFIX.length());
    }
}
