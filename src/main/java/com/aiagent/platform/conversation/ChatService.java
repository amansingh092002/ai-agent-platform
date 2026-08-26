package com.aiagent.platform.conversation;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.approval.ApprovalService;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.guardrail.GuardrailContext;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.PolicyDecision;
import com.aiagent.platform.guardrail.PolicyDecisionAction;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.tool.AgentRuntime;
import com.aiagent.platform.tool.AgentRuntimeResult;
import com.aiagent.platform.trace.AgentTraceExecutionType;
import com.aiagent.platform.trace.AgentTraceStatus;
import com.aiagent.platform.trace.TraceRecorder;
import com.aiagent.platform.trace.TraceStepType;
import com.aiagent.platform.voice.PendingTransferRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates the public chat flow: resolve agent -> check ACTIVE -> load/create conversation
 * -> verify conversation ownership -> build bounded context (history, memory, knowledge -- see
 * {@link ConversationContextBuilder}) -> run the {@link AgentRuntime} tool-calling loop (which
 * itself calls {@code LlmUsageGuard} -- quota checking and the actual provider call -- once per
 * round-trip) -> persist both messages -> return. There is still only one pipeline: {@link
 * AgentRuntime} is an orchestration layer in front of the same {@code LlmUsageGuard} every
 * request already went through, not a second one. An agent with no knowledge bases attached and
 * no stored memory goes through this pipeline with both context builders short-circuiting to an
 * empty result and with zero tools offered (see {@code AgentRuntime}'s Javadoc), producing
 * byte-for-byte the same {@link com.aiagent.platform.llm.LlmCompletionRequest} it always did.
 *
 * <p>A memory or knowledge retrieval failure (e.g. the embedding provider is unreachable) never
 * fails the whole chat request -- see {@link ConversationContextBuilder}'s Javadoc -- it is
 * logged server-side (with the request's correlation id) and the conversation simply proceeds
 * without that context, exactly as if the agent had no knowledge bases/stored memory for this one
 * message. Basic chat must keep working even when RAG/memory-specific infrastructure is degraded.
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

    /** Deliberately generic -- never names the tool, the agent's action, or any argument value; both the dashboard chat and the public widget surface exactly this same text (see {@code ChatResponse}'s Javadoc). */
    private static final String APPROVAL_PENDING_MESSAGE =
            "This request needs a quick review before it can be completed. You'll see the result here once it's approved.";

    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final AgentRuntime agentRuntime;
    private final ApprovalService approvalService;
    private final ConversationContextBuilder contextBuilder;
    private final TraceRecorder traceRecorder;
    private final GuardrailEngine guardrailEngine;
    private final PendingTransferRegistry pendingTransferRegistry;
    private final TransactionTemplate transactionTemplate;

    public ChatService(
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository,
            AgentRuntime agentRuntime,
            ApprovalService approvalService,
            ConversationContextBuilder contextBuilder,
            TraceRecorder traceRecorder,
            GuardrailEngine guardrailEngine,
            PendingTransferRegistry pendingTransferRegistry,
            PlatformTransactionManager transactionManager) {
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.agentRuntime = agentRuntime;
        this.approvalService = approvalService;
        this.contextBuilder = contextBuilder;
        this.traceRecorder = traceRecorder;
        this.guardrailEngine = guardrailEngine;
        this.pendingTransferRegistry = pendingTransferRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ChatResult sendMessage(UUID agentId, UUID conversationId, String userMessageContent) {
        return sendMessage(agentId, conversationId, userMessageContent, false);
    }

    /**
     * {@code dryRun=true} is used ONLY by Phase L's evaluation runner and trace replay -- it
     * routes every tool call this turn resolves to through a {@link
     * com.aiagent.platform.tool.ToolExecutionContext} that costly/external tools must honor (see
     * its Javadoc), and every real customer channel (widget, WhatsApp, voice's non-streaming
     * fallback) keeps calling the 3-arg overload above, which is unaffected by anything below.
     *
     * <p><strong>Trace recording (Phase L):</strong> best-effort, via {@link #traceRecorder} --
     * see its Javadoc for why a trace write failure never surfaces here. Memory/RAG retrieval
     * timing is measured directly around the two existing {@link #contextBuilder} calls below
     * (no change to {@link ConversationContextBuilder} itself); LLM/tool round-trip steps come
     * back attached to {@code runtimeResult} (see {@link AgentRuntimeResult#steps()}).
     */
    public ChatResult sendMessage(UUID agentId, UUID conversationId, String userMessageContent, boolean dryRun) {
        PreparedChat prepared = transactionTemplate.execute(status -> prepare(agentId, conversationId));
        UUID organizationId = prepared.agent().getOrganizationId();
        ConversationChannel channel = prepared.conversation().getChannel();
        UUID convId = prepared.conversation().getId();

        UUID traceId = traceRecorder.startTrace(
                organizationId, agentId, convId, channel, dryRun ? AgentTraceExecutionType.EVALUATION : AgentTraceExecutionType.CHAT, null);
        traceRecorder.recordStep(traceId, TraceStepType.REQUEST, "user_message", true, 0, userMessageContent, null, null);

        // Phase M: checked BEFORE the LLM is ever called -- see GuardrailEngine#evaluateInput's
        // Javadoc on why a BLOCK_AND_RESPOND/ESCALATE decision here skips the LLM entirely (no
        // cost, no delay, and the model's own judgment is never consulted for a deterministic
        // safety decision).
        PolicyDecision inputDecision = guardrailEngine.evaluateInput(
                GuardrailContext.forInput(organizationId, agentId, channel, convId, dryRun, userMessageContent));
        if (inputDecision.flagged()) {
            traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, inputDecision.reasonCode(), true, 0, userMessageContent, "flagged", null);
        }
        if (inputDecision.action() == PolicyDecisionAction.BLOCK_AND_RESPOND
                || inputDecision.action() == PolicyDecisionAction.ESCALATE) {
            traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, inputDecision.reasonCode(), false, 0, userMessageContent, inputDecision.safeMessage(), null);
            if (inputDecision.action() == PolicyDecisionAction.ESCALATE && channel == ConversationChannel.VOICE) {
                pendingTransferRegistry.requestTransfer(convId, inputDecision.reasonCode());
            }
            ConversationMessage safeAssistantMessage = transactionTemplate.execute(
                    status -> persistBoth(convId, userMessageContent, safeResponse(inputDecision.safeMessage())));
            traceRecorder.recordStep(traceId, TraceStepType.FINAL_RESPONSE, "assistant_message", true, 0, null, inputDecision.safeMessage(), null);
            traceRecorder.finalizeTrace(traceId, AgentTraceStatus.COMPLETED, null, null);
            return ChatResult.completed(convId, safeAssistantMessage, traceId);
        }

        List<LlmMessage> messages = new ArrayList<>(prepared.history());
        messages.add(new LlmMessage(LlmMessageRole.USER, userMessageContent));

        long memoryStart = System.nanoTime();
        String memoryContext = contextBuilder.buildMemoryContext(prepared.agent(), prepared.conversation());
        traceRecorder.recordStep(traceId, TraceStepType.MEMORY_RETRIEVAL, "memory_context", true, elapsedMillis(memoryStart), null, memoryContext, null);

        long ragStart = System.nanoTime();
        String knowledgeContext = contextBuilder.buildKnowledgeContext(prepared.agent(), userMessageContent);
        traceRecorder.recordStep(traceId, TraceStepType.RAG_RETRIEVAL, "knowledge_context", true, elapsedMillis(ragStart), userMessageContent, knowledgeContext, null);

        AgentRuntimeResult runtimeResult;
        try {
            runtimeResult = agentRuntime.execute(prepared.agent(), prepared.conversation(), messages, memoryContext, knowledgeContext, dryRun);
        } catch (RuntimeException ex) {
            traceRecorder.finalizeTrace(traceId, AgentTraceStatus.FAILED, ex.getClass().getSimpleName(), "The agent failed to produce a response.");
            throw ex;
        }
        traceRecorder.recordRuntimeSteps(traceId, runtimeResult.steps());

        if (runtimeResult.isPendingApproval()) {
            UUID approvalId = approvalService.createApprovalRequest(runtimeResult.pendingApproval(), traceId);
            // The user's message genuinely was received and is legitimately paused for human
            // review -- not a failure -- so, unlike the ordinary failure path below (which never
            // persists anything, letting the visitor safely retry), it is saved now. The
            // assistant's reply is persisted later, whenever the human decision resolves this
            // approval (see ApprovalService), using the exact same persistAssistantMessage this
            // class uses for its own normal completions.
            transactionTemplate.executeWithoutResult(
                    status -> persistUserMessage(convId, userMessageContent));
            traceRecorder.finalizeTrace(traceId, AgentTraceStatus.APPROVAL_PAUSED, null, null);
            return ChatResult.approvalRequired(convId, approvalId, APPROVAL_PENDING_MESSAGE, traceId);
        }

        LlmCompletionResponse finalResponse = applyOutputGuardrail(traceId, organizationId, agentId, channel, convId, dryRun, runtimeResult.response());

        ConversationMessage assistantMessage = transactionTemplate.execute(
                status -> persistBoth(convId, userMessageContent, finalResponse));
        traceRecorder.recordStep(traceId, TraceStepType.FINAL_RESPONSE, "assistant_message", true, 0, null, finalResponse.text(), null);
        traceRecorder.finalizeTrace(traceId, AgentTraceStatus.COMPLETED, null, null);

        return ChatResult.completed(convId, assistantMessage, traceId);
    }

    /**
     * Checked AFTER the LLM produced a completed response, BEFORE it is persisted/returned -- see
     * {@link GuardrailEngine#evaluateOutput}'s Javadoc. {@code ESCALATE} here is treated the same
     * as {@code BLOCK_AND_RESPOND} (the original text is never exposed; there is no safe way to
     * "escalate" content that has already been fully generated other than replacing it and
     * handing off).
     */
    private LlmCompletionResponse applyOutputGuardrail(
            UUID traceId, UUID organizationId, UUID agentId, ConversationChannel channel, UUID conversationId, boolean dryRun, LlmCompletionResponse response) {
        PolicyDecision outputDecision = guardrailEngine.evaluateOutput(
                GuardrailContext.forOutput(organizationId, agentId, channel, conversationId, dryRun, response.text()));
        if (outputDecision.isAllow()) {
            return response;
        }
        traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, outputDecision.reasonCode(),
                outputDecision.action() == PolicyDecisionAction.REDACT, 0, response.text(),
                outputDecision.redactedText() != null ? outputDecision.redactedText() : outputDecision.safeMessage(), null);

        if (outputDecision.action() == PolicyDecisionAction.REDACT) {
            return withText(response, outputDecision.redactedText());
        }
        if (outputDecision.action() == PolicyDecisionAction.ESCALATE && channel == ConversationChannel.VOICE) {
            pendingTransferRegistry.requestTransfer(conversationId, outputDecision.reasonCode());
        }
        return safeResponse(outputDecision.safeMessage());
    }

    private LlmCompletionResponse withText(LlmCompletionResponse response, String newText) {
        return new LlmCompletionResponse(
                newText, response.provider(), response.model(), response.inputTokens(), response.outputTokens(), response.totalTokens(),
                response.metadata(), response.toolCalls());
    }

    private LlmCompletionResponse safeResponse(String text) {
        return new LlmCompletionResponse(text, null, null, 0, 0, 0, java.util.Map.of());
    }

    private long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private PreparedChat prepare(UUID agentId, UUID conversationId) {
        Agent agent = agentRepository.findById(agentId).orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() != AgentStatus.ACTIVE) {
            throw new AgentNotActiveException();
        }

        Conversation conversation =
                conversationId != null ? resolveExistingConversation(conversationId, agent) : createConversation(agent);

        return new PreparedChat(agent, conversation, contextBuilder.loadHistory(conversation.getId()));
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

    private ConversationMessage persistBoth(UUID conversationId, String userMessageContent, LlmCompletionResponse response) {
        persistUserMessage(conversationId, userMessageContent);
        return persistAssistantMessage(conversationId, response);
    }

    private void persistUserMessage(UUID conversationId, String userMessageContent) {
        ConversationMessage userMessage = new ConversationMessage();
        userMessage.setConversationId(conversationId);
        userMessage.setRole(ConversationMessageRole.USER);
        userMessage.setContent(userMessageContent);
        conversationMessageRepository.save(userMessage);
    }

    private ConversationMessage persistAssistantMessage(UUID conversationId, LlmCompletionResponse response) {
        ConversationMessage assistantMessage = new ConversationMessage();
        assistantMessage.setConversationId(conversationId);
        assistantMessage.setRole(ConversationMessageRole.ASSISTANT);
        assistantMessage.setContent(response.text());
        assistantMessage.setTokenCount(response.outputTokens());
        return conversationMessageRepository.save(assistantMessage);
    }

    /** {@code traceId} (Phase L) is nullable and purely observational -- see {@link TraceRecorder}'s Javadoc; every pre-existing caller keeps working via the two 5-arg factories below, which default it to {@code null}. */
    public record ChatResult(UUID conversationId, ChatState state, ConversationMessage assistantMessage, UUID approvalId, String safeMessage, UUID traceId) {

        public static ChatResult completed(UUID conversationId, ConversationMessage assistantMessage) {
            return new ChatResult(conversationId, ChatState.COMPLETED, assistantMessage, null, null, null);
        }

        public static ChatResult completed(UUID conversationId, ConversationMessage assistantMessage, UUID traceId) {
            return new ChatResult(conversationId, ChatState.COMPLETED, assistantMessage, null, null, traceId);
        }

        public static ChatResult approvalRequired(UUID conversationId, UUID approvalId, String safeMessage) {
            return new ChatResult(conversationId, ChatState.APPROVAL_REQUIRED, null, approvalId, safeMessage, null);
        }

        public static ChatResult approvalRequired(UUID conversationId, UUID approvalId, String safeMessage, UUID traceId) {
            return new ChatResult(conversationId, ChatState.APPROVAL_REQUIRED, null, approvalId, safeMessage, traceId);
        }
    }

    private record PreparedChat(Agent agent, Conversation conversation, List<LlmMessage> history) {
    }
}
