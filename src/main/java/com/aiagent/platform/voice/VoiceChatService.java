package com.aiagent.platform.voice;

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
 * The Voice "Channel Adapter" the phase's architecture principle calls for (see section 1's
 * diagram: {@code Telephony Provider -> Voice Channel Adapter -> Voice Session -> AgentRuntime ->
 * Voice Response}). This is the ONLY class that knows about both {@code ChatService} and
 * voice-specific concerns ({@link PendingTransferRegistry}, {@link TextToSpeechProvider}) -- it
 * never duplicates {@code ChatService}'s pipeline (RAG, memory, tools, approval, {@code
 * LlmUsageGuard}), it only resolves a stable conversation identity, forwards to the exact same
 * {@link ChatService#sendMessage} every other channel already uses, and translates the result
 * into a {@link VoiceTurnOutcome} the webhook layer turns into TwiML.
 *
 * <p><strong>Conversation identity:</strong> mirrors {@code WhatsAppChatService} exactly -- a
 * deterministic {@code "voice:" + phone} visitor id, resolved-or-created BEFORE ever calling
 * {@code ChatService}, so the SAME customer's later calls (and a future cross-call memory lookup)
 * land on identity built from the same convention {@code MemorySubjectRef#fromVisitorId} already
 * understands.
 */
@Service
public class VoiceChatService {

    private static final Logger log = LoggerFactory.getLogger(VoiceChatService.class);
    private static final String VOICE_VISITOR_ID_PREFIX = "voice:";

    private final ConversationRepository conversationRepository;
    private final ChatService chatService;
    private final TextToSpeechProvider textToSpeechProvider;
    private final PendingTransferRegistry pendingTransferRegistry;
    private final TransactionTemplate transactionTemplate;

    public VoiceChatService(
            ConversationRepository conversationRepository,
            ChatService chatService,
            TextToSpeechProvider textToSpeechProvider,
            PendingTransferRegistry pendingTransferRegistry,
            PlatformTransactionManager transactionManager) {
        this.conversationRepository = conversationRepository;
        this.chatService = chatService;
        this.textToSpeechProvider = textToSpeechProvider;
        this.pendingTransferRegistry = pendingTransferRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** {@code TransactionTemplate}, not {@code @Transactional} -- may be called via {@code this.} self-invocation from callers in this same class in the future; see {@code WhatsAppWebhookService#firstDelivery}'s Javadoc for the exact bug class this avoids. */
    public Conversation resolveOrCreateConversation(UUID organizationId, UUID agentId, String phoneNumber) {
        String visitorId = VOICE_VISITOR_ID_PREFIX + phoneNumber;
        return transactionTemplate.execute(status -> conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(agentId, ConversationChannel.VOICE, visitorId)
                .orElseGet(() -> {
                    Conversation conversation = new Conversation();
                    conversation.setOrganizationId(organizationId);
                    conversation.setAgentId(agentId);
                    conversation.setVisitorId(visitorId);
                    conversation.setChannel(ConversationChannel.VOICE);
                    conversation.setStatus(ConversationStatus.ACTIVE);
                    return conversationRepository.save(conversation);
                }));
    }

    /**
     * Runs exactly one conversational turn through the unmodified {@code ChatService}, then
     * decides what the webhook layer should do next. Never throws: every failure is caught and
     * turned into a graceful {@link VoiceTurnOutcome#endCall} so a live call can never hang up
     * abruptly on an unhandled exception -- see the phase's own explicit "the agent must fail
     * gracefully" requirement.
     */
    public VoiceTurnOutcome handleTurn(UUID agentId, UUID conversationId, String utterance, String fallbackMessage) {
        try {
            ChatService.ChatResult result = chatService.sendMessage(agentId, conversationId, utterance);

            Object transferReason = pendingTransferRegistry.consume(conversationId).orElse(null);
            if (transferReason != null) {
                return VoiceTurnOutcome.transfer((String) transferReason);
            }

            return switch (result.state()) {
                case APPROVAL_REQUIRED -> VoiceTurnOutcome.waitingForApproval(result.approvalId(), result.safeMessage());
                case COMPLETED -> VoiceTurnOutcome.continueConversation(
                        textToSpeechProvider.prepareForSpeech(result.assistantMessage().getContent()));
                case FAILED -> VoiceTurnOutcome.continueConversation(textToSpeechProvider.prepareForSpeech(result.safeMessage()));
            };
        } catch (RuntimeException ex) {
            log.error("Voice conversation turn failed agentId={} conversationId={}", agentId, conversationId, ex);
            return VoiceTurnOutcome.endCall(fallbackMessage != null ? fallbackMessage
                    : "I'm having trouble completing that right now. Please try calling back shortly.");
        }
    }
}
