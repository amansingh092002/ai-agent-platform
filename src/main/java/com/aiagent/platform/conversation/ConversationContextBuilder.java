package com.aiagent.platform.conversation;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.knowledge.RetrievalService;
import com.aiagent.platform.knowledge.RetrievedContext;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.memory.MemoryContext;
import com.aiagent.platform.memory.MemoryRetrievalService;
import com.aiagent.platform.memory.MemorySubjectRef;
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

/**
 * The single place that decides what reaches the model for one chat turn -- short-term
 * conversational history, long-term memory context, and grounded knowledge context -- each
 * independently bounded (message count / memory count+characters / knowledge token budget, all
 * configurable) so the assembled prompt can never grow unbounded regardless of how long a
 * conversation or how large a customer's memory/knowledge base gets. {@code ChatService}/{@code
 * ApprovalService} call this instead of loading history or retrieving context ad hoc, so this one
 * class is the whole answer to "which messages/context get sent to the LLM."
 *
 * <p>Deliberately three SEPARATELY bounded budgets rather than one master token calculator:
 * conversation history is capped by message count ({@code app.chat.max-history-messages}),
 * memory by count+characters ({@code app.memory.*}, see {@link MemoryRetrievalService}), and
 * knowledge by a token estimate ({@code app.knowledge.retrieval.max-context-tokens}, see {@link
 * RetrievalService}) -- each was already independently bounded before this class existed (see
 * {@code LlmUsageGuard}'s {@code maxTokens} on the completion itself as the final backstop); this
 * class composes them rather than re-deriving a single global limit, keeping each budget owned by
 * the subsystem that actually understands its own content.
 *
 * <p>A memory or knowledge retrieval failure never fails the whole chat turn -- both degrade to
 * "no context of that kind for this turn" and are logged, exactly like {@code ChatService}
 * already did for knowledge retrieval before this class existed.
 */
@Service
public class ConversationContextBuilder {

    private static final Logger log = LoggerFactory.getLogger(ConversationContextBuilder.class);

    private final ConversationMessageRepository conversationMessageRepository;
    private final MemoryRetrievalService memoryRetrievalService;
    private final RetrievalService retrievalService;
    private final int maxHistoryMessages;

    public ConversationContextBuilder(
            ConversationMessageRepository conversationMessageRepository,
            MemoryRetrievalService memoryRetrievalService,
            RetrievalService retrievalService,
            @Value("${app.chat.max-history-messages:20}") int maxHistoryMessages) {
        this.conversationMessageRepository = conversationMessageRepository;
        this.memoryRetrievalService = memoryRetrievalService;
        this.retrievalService = retrievalService;
        this.maxHistoryMessages = maxHistoryMessages;
    }

    /** Bounded by {@code app.chat.max-history-messages}: a long-running conversation must never send unlimited history to the provider. */
    public List<LlmMessage> loadHistory(UUID conversationId) {
        List<ConversationMessage> recentDescending = conversationMessageRepository
                .findByConversationIdOrderBySequenceNumberDesc(conversationId, PageRequest.of(0, maxHistoryMessages));
        List<ConversationMessage> chronological = new ArrayList<>(recentDescending);
        Collections.reverse(chronological);
        return chronological.stream().map(this::toLlmMessage).toList();
    }

    /** Never lets a memory-specific failure take down basic chat -- see the class Javadoc. DB-only (no network call), unlike knowledge retrieval. */
    public String buildMemoryContext(Agent agent, Conversation conversation) {
        try {
            MemorySubjectRef subject = MemorySubjectRef.fromVisitorId(conversation.getVisitorId());
            MemoryContext context = memoryRetrievalService.retrieve(agent.getId(), subject);
            return context.isEmpty() ? null : context.toPromptBlock();
        } catch (RuntimeException ex) {
            log.error(
                    "Memory retrieval failed for agentId={} organizationId={} requestId={}; continuing without memory context",
                    agent.getId(),
                    agent.getOrganizationId(),
                    MDC.get(CorrelationIdFilter.MDC_KEY),
                    ex);
            return null;
        }
    }

    /**
     * Never lets a RAG-specific failure take down basic chat. Runs with no transaction held: may
     * perform a query embedding call (a network round-trip for {@code OpenAiEmbeddingProvider})
     * and a DB-only vector search.
     */
    public String buildKnowledgeContext(Agent agent, String userMessageContent) {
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
}
