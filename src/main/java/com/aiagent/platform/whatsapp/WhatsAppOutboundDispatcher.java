package com.aiagent.platform.whatsapp;

import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The one place that knows how to push a final chat response out over WhatsApp for an arbitrary
 * {@link Conversation} -- used by both {@code WhatsAppChatService} (the initial synchronous
 * reply) and {@code ApprovalService} (the asynchronous reply sent after a human approves/rejects
 * a paused tool call, long after the original webhook request/response cycle ended -- see the
 * phase's own explicit "resume agent execution, send final result back to WhatsApp" requirement).
 * Centralizing this here means {@code ApprovalService} does not need its own WhatsApp-specific
 * knowledge beyond "is this conversation's channel WhatsApp" -- see its Javadoc.
 *
 * <p>A no-op for a non-WhatsApp conversation, and best-effort (never throws, mirrors {@code
 * ConversationContextBuilder#buildMemoryContext}'s identical "never fail the whole flow over a
 * best-effort side effect" reasoning) for a WhatsApp one -- a failed outbound delivery must never
 * fail the approval/chat flow that produced the response in the first place.
 */
@Component
public class WhatsAppOutboundDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppOutboundDispatcher.class);
    private static final String WHATSAPP_VISITOR_ID_PREFIX = "whatsapp:";

    private final OrganizationWhatsAppConnectionRepository connectionRepository;
    private final WhatsAppProvider whatsAppProvider;

    public WhatsAppOutboundDispatcher(OrganizationWhatsAppConnectionRepository connectionRepository, WhatsAppProvider whatsAppProvider) {
        this.connectionRepository = connectionRepository;
        this.whatsAppProvider = whatsAppProvider;
    }

    public void dispatchFinalResponse(Conversation conversation, String text) {
        if (conversation.getChannel() != ConversationChannel.WHATSAPP || text == null || text.isBlank()) {
            return;
        }
        try {
            Optional<OrganizationWhatsAppConnection> connection = connectionRepository.findByOrganizationId(conversation.getOrganizationId());
            if (connection.isEmpty() || connection.get().getStatus() != WhatsAppConnectionStatus.CONNECTED) {
                log.warn("Could not dispatch WhatsApp response: no active connection organizationId={}", conversation.getOrganizationId());
                return;
            }
            String phone = extractPhone(conversation.getVisitorId());
            if (phone == null) {
                log.warn("Could not dispatch WhatsApp response: conversationId={} has no WhatsApp-derived visitorId", conversation.getId());
                return;
            }
            WhatsAppSendResult result = whatsAppProvider.sendTextMessage(connection.get(), phone, text);
            if (!result.success()) {
                log.warn("WhatsApp response dispatch failed organizationId={} reason={}", conversation.getOrganizationId(), result.safeFailureReason());
            }
        } catch (RuntimeException ex) {
            log.error("Unexpected failure dispatching WhatsApp response conversationId={}", conversation.getId(), ex);
        }
    }

    private String extractPhone(String visitorId) {
        if (visitorId == null || !visitorId.startsWith(WHATSAPP_VISITOR_ID_PREFIX)) {
            return null;
        }
        return visitorId.substring(WHATSAPP_VISITOR_ID_PREFIX.length());
    }
}
