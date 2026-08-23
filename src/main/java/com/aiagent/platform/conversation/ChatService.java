package com.aiagent.platform.conversation;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.knowledge.RetrievalService;
import com.aiagent.platform.knowledge.RetrievedContext;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.tool.AgentRuntime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates the public chat flow: resolve agent -> check ACTIVE -> load/create conversation
 * -> verify conversation ownership -> load bounded history -> retrieve grounded knowledge
 * context (if the agent has any knowledge bases attached, see {@link RetrievalService}) -> run
 * the {@link AgentRuntime} tool-calling loop (which itself calls {@link LlmUsageGuard} -- quota
 * checking and the actual provider call -- once per round-trip) -> persist both messages ->
 * return. There is still only one pipeline: {@link AgentRuntime} is an orchestration layer in
 * front of the same {@link LlmUsageGuard} every request already went through, not a second one.
 * An agent with no knowledge bases attached goes through this pipeline with retrieval
 * short-circuiting to an empty result on its very first check (see {@link
 * RetrievalService#retrieve}) and with zero tools offered (see {@code AgentRuntime}'s Javadoc),
 * producing byte-for-byte the same {@link com.aiagent.platform.llm.LlmCompletionRequest} it
 * always did.
 *
 * <p>A retrieval failure (e.g. the embedding provider is unreachable) never fails the whole chat
 * request -- it is logged server-side (with the request's correlation id) and the conversation
 * simply proceeds without grounded context, exactly as if the agent had no knowledge bases
 * attached for this one message. Basic chat must keep working even when RAG-specific
 * infrastructure is degraded.
 *
 * <p><strong>Transaction boundaries:</strong> deliberately NOT a single {@code @Transactional}
 * method. {@link #sendMessage} uses an injected {@link TransactionTemplate} for exactly two
 * short, separate transactions -- "prepare" (resolve agent/conversation, load history) and
 * "persist" (save both messages) -- with the {@link AgentRuntime} call (which may involve
 * multiple real network round-trips to an LLM provider, plus any tool executions, when tool
 * calling is active) sitting entirely outside any transaction in between. This mirrors {@link
 * LlmUsageGuard}'s own internal transaction handling and is why it does not go through this
 * class's own {@code @Transactional} methods, avoiding the same Spring AOP self-invocation
 * pitfall.
 *
 * <p>On provider (or tool-loop-limit) failure, the exception propagates before this class ever
 * reaches its "persist" step -- so neither the user message nor a fabricated assistant message
 * is ever saved. The visitor can simply retry the same request; nothing was left half-written.
 *
 * <p><strong>Tool calls/results are never persisted:</strong> only the original user message and
 * the loop's final text response become {@code ConversationMessage} rows -- exactly the same two
 * rows this method has always persisted. Intermediate tool-call/tool-result turns exist only in
 * {@link AgentRuntime}'s in-memory working message list for the duration of one {@link
 * #sendMessage} call; a later turn's history never includes them. This keeps the end-user-visible
 * transcript clean (per this phase's spec) and needs no schema change, at the cost of the model
 * not seeing *which* tool it called on a past turn if the conversation continues -- only that
 * turn's final answer, same as a human reading the transcript would.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final AgentRuntime agentRuntime;
    private final RetrievalService retrievalService;
    private final TransactionTemplate transactionTemplate;
    private final int maxHistoryMessages;

    public ChatService(
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository,
            AgentRuntime agentRuntime,
            RetrievalService retrievalService,
            PlatformTransactionManager transactionManager,
            @Value("${app.chat.max-history-messages:20}") int maxHistoryMessages) {
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.agentRuntime = agentRuntime;
        this.retrievalService = retrievalService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxHistoryMessages = maxHistoryMessages;
    }

    public ChatResult sendMessage(UUID agentId, UUID conversationId, String userMessageContent) {
        PreparedChat prepared = transactionTemplate.execute(status -> prepare(agentId, conversationId));

        List<LlmMessage> messages = new ArrayList<>(prepared.history());
        messages.add(new LlmMessage(LlmMessageRole.USER, userMessageContent));

        String knowledgeContext = retrieveKnowledgeContext(prepared.agent(), userMessageContent);

        LlmCompletionResponse response =
                agentRuntime.execute(prepared.agent(), prepared.conversation(), messages, knowledgeContext);

        ConversationMessage assistantMessage = transactionTemplate.execute(
                status -> persist(prepared.conversation().getId(), userMessageContent, response));

        return new ChatResult(prepared.conversation().getId(), assistantMessage);
    }

    /**
     * Never lets a RAG-specific failure take down basic chat -- see the class Javadoc. Runs
     * outside any transaction, same as the LLM completion call itself: it may perform a query
     * embedding call (a network round-trip for {@code OpenAiEmbeddingProvider}) and a DB-only
     * vector search.
     */
    private String retrieveKnowledgeContext(Agent agent, String userMessageContent) {
        try {
            RetrievedContext context = retrievalService.retrieve(agent.getOrganizationId(), agent.getId(), userMessageContent);
            return context.isEmpty() ? null : context.toPromptBlock();
        } catch (RuntimeException ex) {
            log.error(
                    "Knowledge retrieval failed for agentId={} organizationId={} requestId={}; continuing without grounded context",
                    agent.getId(),
                    agent.getOrganizationId(),
                    MDC.get(CorrelationIdFilter.MDC_KEY),
                    ex);
            return null;
        }
    }

    private PreparedChat prepare(UUID agentId, UUID conversationId) {
        Agent agent = agentRepository.findById(agentId).orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() != AgentStatus.ACTIVE) {
            throw new AgentNotActiveException();
        }

        Conversation conversation =
                conversationId != null ? resolveExistingConversation(conversationId, agent) : createConversation(agent);

        return new PreparedChat(agent, conversation, loadHistory(conversation.getId()));
    }

    private Conversation resolveExistingConversation(UUID conversationId, Agent agent) {
        Conversation conversation = conversationRepository.findByIdAndAgentId(conversationId, agent.getId())
                .orElseThrow(ConversationNotFoundException::new);
        // Defense in depth: conversation.organizationId is denormalized specifically so this
        // check doesn't rely solely on the agentId join above ever staying correct.
        if (!conversation.getOrganizationId().equals(agent.getOrganizationId())) {
            throw new ConversationNotFoundException();
        }
        return conversation;
    }

    private Conversation createConversation(Agent agent) {
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(agent.getOrganizationId());
        conversation.setAgentId(agent.getId());
        conversation.setVisitorId(UUID.randomUUID().toString());
        conversation.setStatus(ConversationStatus.ACTIVE);
        return conversationRepository.save(conversation);
    }

    /** Bounded by {@code app.chat.max-history-messages}: a long-running conversation must never send unlimited history to the provider. */
    private List<LlmMessage> loadHistory(UUID conversationId) {
        List<ConversationMessage> recentDescending = conversationMessageRepository
                .findByConversationIdOrderBySequenceNumberDesc(conversationId, PageRequest.of(0, maxHistoryMessages));
        List<ConversationMessage> chronological = new ArrayList<>(recentDescending);
        Collections.reverse(chronological);
        return chronological.stream().map(this::toLlmMessage).toList();
    }

    private LlmMessage toLlmMessage(ConversationMessage message) {
        LlmMessageRole role =
                switch (message.getRole()) {
                    case USER -> LlmMessageRole.USER;
                    case ASSISTANT -> LlmMessageRole.ASSISTANT;
                    case SYSTEM -> throw new IllegalStateException(
                            "SYSTEM-role conversation messages are never persisted or sent as history in this phase");
                };
        return new LlmMessage(role, message.getContent());
    }

    private ConversationMessage persist(UUID conversationId, String userMessageContent, LlmCompletionResponse response) {
        ConversationMessage userMessage = new ConversationMessage();
        userMessage.setConversationId(conversationId);
        userMessage.setRole(ConversationMessageRole.USER);
        userMessage.setContent(userMessageContent);
        conversationMessageRepository.save(userMessage);

        ConversationMessage assistantMessage = new ConversationMessage();
        assistantMessage.setConversationId(conversationId);
        assistantMessage.setRole(ConversationMessageRole.ASSISTANT);
        assistantMessage.setContent(response.text());
        assistantMessage.setTokenCount(response.outputTokens());
        return conversationMessageRepository.save(assistantMessage);
    }

    public record ChatResult(UUID conversationId, ConversationMessage assistantMessage) {
    }

    private record PreparedChat(Agent agent, Conversation conversation, List<LlmMessage> history) {
    }
}
