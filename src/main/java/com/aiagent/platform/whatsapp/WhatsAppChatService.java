package com.aiagent.platform.whatsapp;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.customer360.CustomerIdentityService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The WhatsApp "Channel Adapter" the phase's architecture principle calls for (see section 1's
 * diagram: {@code WhatsApp -> Webhook -> Normalize -> Resolve org/agent -> Existing AgentRuntime
 * -> Normalize outgoing -> WhatsApp Cloud API}). This is the ONLY class that knows about both
 * {@link ChatService} and {@link WhatsAppProvider} for the initial, synchronous leg of a
 * conversation turn -- it never duplicates {@code ChatService}'s pipeline (RAG, memory, tools,
 * approval, {@code LlmUsageGuard}), it only resolves a stable conversation identity and forwards
 * to the exact same {@link ChatService#sendMessage} every other channel already uses.
 *
 * <p><strong>Conversation identity:</strong> {@link ChatService#sendMessage} always mints a
 * brand-new random {@code visitorId} when given a {@code null} conversationId -- correct for a
 * first-time web visitor, wrong for WhatsApp, where the SAME customer sends many separate inbound
 * webhook deliveries over time and must land in the SAME conversation (and, via {@link
 * com.aiagent.platform.memory.MemorySubjectRef#fromVisitorId}, the same memory subject). {@link
 * #resolveOrCreateConversation} builds a deterministic {@code "whatsapp:" + phone} visitor id
 * instead and resolves-or-creates the conversation BEFORE ever calling {@code ChatService}, so
 * that shared pipeline runs completely unmodified.
 */
@Service
public class WhatsAppChatService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppChatService.class);
    private static final String WHATSAPP_VISITOR_ID_PREFIX = "whatsapp:";

    private final ConversationRepository conversationRepository;
    private final ChatService chatService;
    private final WhatsAppOutboundDispatcher outboundDispatcher;
    private final CustomerIdentityService customerIdentityService;
    private final TransactionTemplate transactionTemplate;

    public WhatsAppChatService(
            ConversationRepository conversationRepository,
            ChatService chatService,
            WhatsAppOutboundDispatcher outboundDispatcher,
            CustomerIdentityService customerIdentityService,
            PlatformTransactionManager transactionManager) {
        this.conversationRepository = conversationRepository;
        this.chatService = chatService;
        this.outboundDispatcher = outboundDispatcher;
        this.customerIdentityService = customerIdentityService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * {@code fromPhone} must already be the verified sender identity Meta's webhook payload
     * reported (see {@code WhatsAppWebhookService}) -- never anything derived from message text.
     * Never throws: every failure path (agent not found/inactive, tool loop limit, provider
     * error) is caught and logged so the webhook handler can always safely acknowledge Meta.
     */
    public void handleInboundMessage(UUID organizationId, UUID agentId, String fromPhone, String text) {
        handleInboundMessage(organizationId, agentId, fromPhone, text, false);
    }

    /**
     * Phase Q1.1: {@code dryRun=true} only when this call originates from journey evaluation (see
     * {@code JourneyActionExecutor}/{@code EvaluationRunner}'s journey-case path) -- never during a
     * real webhook delivery. Resolving/creating the conversation still happens for real (a harmless
     * new row scoped to the evaluation's own organization, exactly like {@code EvaluationRunner}'s
     * existing CHAT-case path already creates a real {@code Conversation} per case), and {@code
     * ChatService#sendMessage}'s own {@code dryRun} flag still simulates every tool's real side
     * effect exactly as it already does for Phase L. The ONE additional thing dry-run mode does
     * here that {@code ChatService} alone cannot: it skips {@link WhatsAppOutboundDispatcher},
     * since a channel's own outbound push happens outside {@code AgentRuntime}/tools entirely --
     * without this, a dry-run evaluation would still send a real WhatsApp message.
     */
    public void handleInboundMessage(UUID organizationId, UUID agentId, String fromPhone, String text, boolean dryRun) {
        try {
            Conversation conversation = resolveOrCreateConversation(organizationId, agentId, fromPhone);
            ChatService.ChatResult result = chatService.sendMessage(agentId, conversation.getId(), text, dryRun);
            String outboundText = switch (result.state()) {
                case COMPLETED -> result.assistantMessage().getContent();
                case APPROVAL_REQUIRED -> result.safeMessage();
                case FAILED -> result.safeMessage();
            };
            if (dryRun) {
                log.info("Dry-run WhatsApp dispatch simulated (no real message sent) organizationId={} agentId={}", organizationId, agentId);
            } else {
                outboundDispatcher.dispatchFinalResponse(conversation, outboundText);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to process inbound WhatsApp message organizationId={} agentId={}", organizationId, agentId, ex);
        }
    }

    /** {@link TransactionTemplate}, not {@code @Transactional} -- called via {@code this.} from {@link #handleInboundMessage} in the same class, which an AOP-proxy-based annotation would silently miss (see {@code WhatsAppWebhookService#firstDelivery}'s identical Javadoc for the failure this avoids). */
    Conversation resolveOrCreateConversation(UUID organizationId, UUID agentId, String fromPhone) {
        String visitorId = WHATSAPP_VISITOR_ID_PREFIX + fromPhone;
        return transactionTemplate.execute(status -> conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(agentId, ConversationChannel.WHATSAPP, visitorId)
                .orElseGet(() -> {
                    Conversation conversation = new Conversation();
                    conversation.setOrganizationId(organizationId);
                    conversation.setAgentId(agentId);
                    conversation.setVisitorId(visitorId);
                    conversation.setChannel(ConversationChannel.WHATSAPP);
                    conversation.setStatus(ConversationStatus.ACTIVE);
                    // Phase Q1: fromPhone is Meta's own verified sender identity (see this method's
                    // caller), so this is the same phone-native, provider-verified trusted-match rule
                    // CustomerIdentityService already applies for every other WhatsApp/Voice identity.
                    conversation.setCustomerId(
                            customerIdentityService.resolveOrCreateChannelIdentity(organizationId, ConversationChannel.WHATSAPP, fromPhone, true)
                                    .getCustomerId());
                    return conversationRepository.save(conversation);
                }));
    }
}
