package com.aiagent.platform.instagram;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The Instagram "Channel Adapter" the phase's architecture principle calls for (see section 2's
 * diagram: {@code Instagram -> Webhook -> Instagram Channel Adapter -> ChannelAgentRouter ->
 * Existing ChatService/AgentRuntime -> Response -> Instagram Provider -> Customer}). This is the
 * ONLY class that knows about both {@link ChatService} and {@link InstagramProvider} for the
 * initial, synchronous leg of a conversation turn -- it never duplicates {@code ChatService}'s
 * pipeline (RAG, memory, tools, approval, {@code LlmUsageGuard}), it only resolves a stable
 * conversation identity and forwards to the exact same {@link ChatService#sendMessage} every
 * other channel already uses. Mirrors {@code WhatsAppChatService} exactly.
 *
 * <p><strong>Conversation identity:</strong> {@link ChatService#sendMessage} always mints a
 * brand-new random {@code visitorId} when given a {@code null} conversationId -- correct for a
 * first-time web visitor, wrong for Instagram, where the SAME customer sends many separate
 * inbound webhook deliveries over time and must land in the SAME conversation (and, via {@code
 * com.aiagent.platform.memory.MemorySubjectRef#fromVisitorId}, the same memory subject). {@link
 * #resolveOrCreateConversation} builds a deterministic {@code "instagram:" + externalUserId}
 * visitor id instead and resolves-or-creates the conversation BEFORE ever calling {@code
 * ChatService}, so that shared pipeline runs completely unmodified.
 */
@Service
public class InstagramChatService {

    private static final Logger log = LoggerFactory.getLogger(InstagramChatService.class);
    static final String INSTAGRAM_VISITOR_ID_PREFIX = "instagram:";

    private final ConversationRepository conversationRepository;
    private final ChatService chatService;
    private final InstagramOutboundDispatcher outboundDispatcher;
    private final TransactionTemplate transactionTemplate;

    public InstagramChatService(
            ConversationRepository conversationRepository,
            ChatService chatService,
            InstagramOutboundDispatcher outboundDispatcher,
            PlatformTransactionManager transactionManager) {
        this.conversationRepository = conversationRepository;
        this.chatService = chatService;
        this.outboundDispatcher = outboundDispatcher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * {@code externalUserId} must already be the verified sender identity Meta's webhook payload
     * reported (see {@code InstagramWebhookService}) -- never anything derived from message text.
     * Never throws: every failure path (agent not found/inactive, tool loop limit, provider
     * error) is caught and logged so the webhook handler can always safely acknowledge Meta.
     */
    public void handleInboundMessage(UUID organizationId, UUID agentId, String externalUserId, String text) {
        try {
            Conversation conversation = resolveOrCreateConversation(organizationId, agentId, externalUserId);
            ChatService.ChatResult result = chatService.sendMessage(agentId, conversation.getId(), text);
            String outboundText = switch (result.state()) {
                case COMPLETED -> result.assistantMessage().getContent();
                case APPROVAL_REQUIRED -> result.safeMessage();
                case FAILED -> result.safeMessage();
            };
            outboundDispatcher.dispatchFinalResponse(conversation, outboundText);
        } catch (RuntimeException ex) {
            log.error("Failed to process inbound Instagram message organizationId={} agentId={}", organizationId, agentId, ex);
        }
    }

    /** {@link TransactionTemplate}, not {@code @Transactional} -- called via {@code this.} from {@link #handleInboundMessage} in the same class, which an AOP-proxy-based annotation would silently miss (see {@code WhatsAppWebhookService#firstDelivery}'s identical Javadoc for the failure this avoids). */
    Conversation resolveOrCreateConversation(UUID organizationId, UUID agentId, String externalUserId) {
        String visitorId = INSTAGRAM_VISITOR_ID_PREFIX + externalUserId;
        return transactionTemplate.execute(status -> conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(agentId, ConversationChannel.INSTAGRAM, visitorId)
                .orElseGet(() -> {
                    Conversation conversation = new Conversation();
                    conversation.setOrganizationId(organizationId);
                    conversation.setAgentId(agentId);
                    conversation.setVisitorId(visitorId);
                    conversation.setChannel(ConversationChannel.INSTAGRAM);
                    conversation.setStatus(ConversationStatus.ACTIVE);
                    return conversationRepository.save(conversation);
                }));
    }
}
