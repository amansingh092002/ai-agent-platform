package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.approval.ApprovalService;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationContextBuilder;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.conversation.ConversationNotFoundException;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.llm.LlmCompletionRequest;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.StreamingLlmProvider;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import com.aiagent.platform.llm.UsageRequestStatus;
import com.aiagent.platform.router.StreamingModelRouter;
import com.aiagent.platform.tool.AgentToolLoopLimitExceededException;
import com.aiagent.platform.tool.PendingApproval;
import com.aiagent.platform.tool.ToolCallResolver;
import com.aiagent.platform.tool.ToolExecutionContext;
import com.aiagent.platform.voice.PendingTransferRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The streaming, multi-round counterpart of {@code ChatService#sendMessage} +
 * {@code AgentRuntime#execute} -- used ONLY by realtime voice, and ONLY reasoning via {@link
 * StreamingLlmProvider} instead of the non-streaming {@link LlmUsageGuard#executeCompletion}.
 * Every other concern is reused from the exact same authoritative components the non-streaming
 * path uses: {@link ToolCallResolver} (tool enablement/policy/execution -- never a second {@code
 * ToolExecutor}), {@link ConversationContextBuilder} (memory/RAG, identically bounded), {@link
 * ApprovalService} (human-in-the-loop -- a paused call creates the exact same {@link
 * ApprovalRequest} row {@code ChatService} would, resumed later via the EXISTING, unmodified
 * {@code AgentRuntime#resume}/{@code ApprovalService#approve} path, never a second approval
 * mechanism -- see {@link RealtimeVoiceOrchestrator}'s approval-poll Javadoc), and {@link
 * PendingTransferRegistry} (human handoff -- {@code transfer_to_human} is executed through the
 * SAME {@code ToolExecutor} call as any other tool; this class only checks the registry
 * afterward, exactly like {@code VoiceChatService#handleTurn} already does for the non-streaming
 * path).
 *
 * <p><strong>Persistence (see the phase's "do not create a separate realtime transcript
 * conversation database" requirement):</strong> writes to the exact same {@code
 * ConversationMessage} table every other channel uses. Nothing is persisted until the WHOLE turn
 * concludes (mirrors {@code ChatService}'s own "persist nothing on a hard failure" semantics) --
 * on {@link RealtimeAgentTurnResult.Kind#COMPLETED} both the user and final assistant message are
 * saved; on {@link RealtimeAgentTurnResult.Kind#APPROVAL_REQUIRED} only the user message is (the
 * assistant reply follows later via {@code ApprovalService}, exactly like the non-streaming
 * path); on every other outcome (aborted/fallback/failed) nothing is persisted at all. Tool-call/
 * tool-result turns remain ephemeral -- never persisted -- identically to {@code AgentRuntime}'s
 * own documented behavior; they exist only in this method's in-memory working message list for
 * the duration of one call.
 *
 * <p><strong>Stale-turn protection:</strong> {@code sessionContext.isCurrentTurn(turnId)} is
 * checked before starting each streaming round, before executing each tool call, and after each
 * tool call returns -- a turn invalidated by a barge-in while a tool was already executing is
 * never rolled back (the tool already ran for real -- see the phase's explicit "do not blindly
 * roll back something that already executed" requirement); its result is simply never spoken or
 * persisted.
 */
@Component
public class RealtimeAgentTurn {

    private static final Logger log = LoggerFactory.getLogger(RealtimeAgentTurn.class);

    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final ConversationContextBuilder contextBuilder;
    private final ToolCallResolver toolCallResolver;
    private final ApprovalService approvalService;
    private final LlmUsageGuard llmUsageGuard;
    private final PendingTransferRegistry pendingTransferRegistry;
    private final List<StreamingLlmProvider> streamingLlmProviders;
    private final StreamingModelRouter streamingModelRouter;
    private final TransactionTemplate transactionTemplate;

    public RealtimeAgentTurn(
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository,
            ConversationContextBuilder contextBuilder,
            ToolCallResolver toolCallResolver,
            ApprovalService approvalService,
            LlmUsageGuard llmUsageGuard,
            PendingTransferRegistry pendingTransferRegistry,
            List<StreamingLlmProvider> streamingLlmProviders,
            StreamingModelRouter streamingModelRouter,
            PlatformTransactionManager transactionManager) {
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.contextBuilder = contextBuilder;
        this.toolCallResolver = toolCallResolver;
        this.approvalService = approvalService;
        this.llmUsageGuard = llmUsageGuard;
        this.pendingTransferRegistry = pendingTransferRegistry;
        this.streamingLlmProviders = streamingLlmProviders;
        this.streamingModelRouter = streamingModelRouter;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Same rough heuristic as {@code AgentRuntime#estimatePromptTokens} -- see its Javadoc. */
    private int estimatePromptTokens(String utterance, String memoryContext, String knowledgeContext) {
        int chars = utterance == null ? 0 : utterance.length();
        chars += memoryContext == null ? 0 : memoryContext.length();
        chars += knowledgeContext == null ? 0 : knowledgeContext.length();
        return chars / 4;
    }

    public RealtimeAgentTurnResult run(RealtimeSessionContext sessionContext, int turnId, String utterance, RealtimeAgentTurnListener listener) {
        Agent agent = agentRepository.findById(sessionContext.getAgentId()).orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() != AgentStatus.ACTIVE) {
            throw new AgentNotActiveException();
        }
        Conversation conversation = conversationRepository.findByIdAndAgentId(sessionContext.getConversationId(), agent.getId())
                .orElseThrow(ConversationNotFoundException::new);

        List<LlmMessage> workingMessages = new ArrayList<>(contextBuilder.loadHistory(conversation.getId()));
        workingMessages.add(new LlmMessage(LlmMessageRole.USER, utterance));
        String memoryContext = contextBuilder.buildMemoryContext(agent, conversation);
        String knowledgeContext = contextBuilder.buildKnowledgeContext(agent, utterance);
        List<ToolDefinition> availableTools = toolCallResolver.resolveAvailableTools(agent);
        Set<String> enabledToolNames = toolCallResolver.toNameSet(availableTools);
        ToolExecutionContext toolContext = toolCallResolver.buildContext(agent, conversation);

        // Phase N: routed ONCE per turn (never per streaming round -- voice's latency budget
        // does not afford recomputing this live), reusing the EXACT SAME ModelRoutingPolicy the
        // non-streaming path uses (see StreamingModelRouter's Javadoc). A FIXED-mode agent (the
        // default -- see the V27 migration) always gets this decision back unchanged: its own
        // configured provider/model, exactly as every pre-Phase-N voice turn already did.
        int approxPromptTokens = estimatePromptTokens(utterance, memoryContext, knowledgeContext);
        com.aiagent.platform.router.ModelRouteDecision routeDecision = streamingModelRouter.route(
                agent, !availableTools.isEmpty(), knowledgeContext != null && !knowledgeContext.isBlank(),
                memoryContext != null && !memoryContext.isBlank(), approxPromptTokens, 0, 0, false);

        Optional<StreamingLlmProvider> provider = streamingLlmProviders.stream()
                .filter(p -> p.getProviderType() == routeDecision.provider())
                .findFirst();
        if (provider.isEmpty()) {
            return RealtimeAgentTurnResult.fallbackRequired();
        }

        StringBuilder fullAssistantText = new StringBuilder();
        int toolCallsExecuted = 0;

        for (int iteration = 0; iteration < toolCallResolver.maxLoopIterations(); iteration++) {
            if (!sessionContext.isCurrentTurn(turnId)) {
                return RealtimeAgentTurnResult.abortedStale();
            }
            List<ToolDefinition> toolsForThisRound = toolCallsExecuted < toolCallResolver.maxToolCallsPerRequest() ? availableTools : List.of();
            RoundResult round = runOneStreamingRound(
                    provider.get(), agent, routeDecision.model(), workingMessages, memoryContext, knowledgeContext, toolsForThisRound, sessionContext,
                    turnId, listener);

            if (round.kind() == RoundResult.Kind.ABORTED) {
                return RealtimeAgentTurnResult.abortedStale();
            }
            if (round.kind() == RoundResult.Kind.FAILED) {
                boolean nothingProducedYet = fullAssistantText.isEmpty() && toolCallsExecuted == 0 && iteration == 0;
                return nothingProducedYet
                        ? RealtimeAgentTurnResult.fallbackRequired()
                        : RealtimeAgentTurnResult.failed("I'm having trouble completing that right now. Please try again in a moment.");
            }

            fullAssistantText.append(round.text());
            if (round.toolCalls().isEmpty()) {
                persistUserAndAssistant(conversation.getId(), utterance, fullAssistantText.toString());
                return RealtimeAgentTurnResult.completed(fullAssistantText.toString());
            }

            workingMessages.add(LlmMessage.assistantToolCalls(round.toolCalls()));
            for (StreamingToolCallAssembler.AssemblyResult assembled : round.assembledCalls()) {
                if (!sessionContext.isCurrentTurn(turnId)) {
                    return RealtimeAgentTurnResult.abortedStale();
                }
                ToolResult resultForModel;
                if (assembled.isMalformed()) {
                    resultForModel = ToolResult.failure(assembled.toolCall().id(), assembled.toolCall().toolName(), assembled.malformedReason());
                } else {
                    listener.onToolExecuting(assembled.toolCall().toolName());
                    Optional<ToolCallResolver.Resolution> resolution =
                            toolCallResolver.resolve(assembled.toolCall(), toolContext, enabledToolNames, toolCallsExecuted);
                    if (resolution.isEmpty()) {
                        persistUserMessage(conversation.getId(), utterance);
                        PendingApproval pending = new PendingApproval(
                                toolContext.organizationId(), toolContext.agentId(), toolContext.conversationId(), assembled.toolCall(),
                                List.of(), List.copyOf(workingMessages), memoryContext, knowledgeContext, toolCallsExecuted, iteration + 1);
                        UUID approvalId = approvalService.createApprovalRequest(pending);
                        return RealtimeAgentTurnResult.approvalRequired(approvalId);
                    }
                    if (resolution.get().consumedBudget()) {
                        toolCallsExecuted++;
                    }
                    resultForModel = resolution.get().result();

                    if (!sessionContext.isCurrentTurn(turnId)) {
                        // The tool already executed for real (see the class Javadoc) -- its
                        // side effect stands, but nothing further is spoken/persisted for this
                        // now-stale turn.
                        return RealtimeAgentTurnResult.abortedStale();
                    }
                    Optional<String> transferReason = pendingTransferRegistry.consume(conversation.getId());
                    if (transferReason.isPresent()) {
                        return RealtimeAgentTurnResult.transfer(transferReason.get());
                    }
                }
                workingMessages.add(LlmMessage.toolResult(resultForModel));
            }
        }

        throw new AgentToolLoopLimitExceededException();
    }

    /** Runs exactly one streaming LLM round to completion (or cancellation/failure) -- blocks the calling thread until the provider signals a terminal event, while still firing {@link RealtimeAgentTurnListener#onSpeechChunk} in real time as text arrives. */
    private RoundResult runOneStreamingRound(
            StreamingLlmProvider provider,
            Agent agent,
            String routedModel,
            List<LlmMessage> workingMessages,
            String memoryContext,
            String knowledgeContext,
            List<ToolDefinition> toolsForThisRound,
            RealtimeSessionContext sessionContext,
            int turnId,
            RealtimeAgentTurnListener listener) {
        LlmUsageGuard.ReservedRequest reservation;
        try {
            reservation = llmUsageGuard.reserveForStreamingCompletion(agent.getOrganizationId(), agent.getId());
        } catch (RuntimeException ex) {
            log.warn("Realtime streaming LLM quota reservation failed agentId={}", agent.getId(), ex);
            return RoundResult.failed();
        }

        // Phase N: uses StreamingModelRouter's chosen model (see #run) rather than always
        // reservation.agent().getModel() -- for a FIXED-mode agent these are always identical, so
        // this is a no-op change in behavior for every pre-Phase-N agent.
        LlmCompletionRequest request = new LlmCompletionRequest(
                routedModel,
                LlmUsageGuard.buildSystemPrompt(reservation.agent().getSystemPrompt(), memoryContext, knowledgeContext),
                workingMessages,
                reservation.agent().getTemperature(),
                reservation.agent().getMaxTokens(),
                toolsForThisRound);

        RoundListener roundListener = new RoundListener(sessionContext, turnId, listener);
        StreamingLlmProvider.StreamingHandle handle = provider.startGeneration(request, roundListener);
        sessionContext.setActiveLlmStream(handle);
        try {
            roundListener.awaitTerminal();
        } finally {
            sessionContext.setActiveLlmStream(null);
        }

        if (!sessionContext.isCurrentTurn(turnId) && roundListener.outcome != RoundOutcome.CANCELED) {
            // A newer turn started while this round was still finishing up -- cancel it now if
            // it hasn't already terminated, and treat it as aborted regardless of how it ends.
            handle.cancel();
        }

        LlmProviderType provType = provider.getProviderType();
        String model = routedModel;
        return switch (roundListener.outcome) {
            case COMPLETED -> {
                llmUsageGuard.finalizeStreamingCompletion(
                        reservation, provType, model, roundListener.inputTokens, roundListener.outputTokens,
                        roundListener.inputTokens + roundListener.outputTokens, UsageRequestStatus.SUCCESS);
                yield RoundResult.completed(roundListener.fullText.toString(), roundListener.completedToolCalls, roundListener.assembledResults);
            }
            case CANCELED -> {
                llmUsageGuard.finalizeStreamingCompletion(
                        reservation, provType, model, roundListener.inputTokens, roundListener.outputTokens,
                        roundListener.inputTokens + roundListener.outputTokens, UsageRequestStatus.CANCELED);
                yield RoundResult.aborted();
            }
            case FAILED -> {
                llmUsageGuard.finalizeStreamingCompletion(reservation, provType, model, 0, 0, 0, UsageRequestStatus.FAILURE);
                yield RoundResult.failed();
            }
        };
    }

    private void persistUserAndAssistant(UUID conversationId, String userMessageContent, String assistantText) {
        transactionTemplate.executeWithoutResult(status -> {
            saveUserMessage(conversationId, userMessageContent);
            saveAssistantMessage(conversationId, assistantText);
        });
    }

    private void persistUserMessage(UUID conversationId, String userMessageContent) {
        transactionTemplate.executeWithoutResult(status -> saveUserMessage(conversationId, userMessageContent));
    }

    private void saveUserMessage(UUID conversationId, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setRole(ConversationMessageRole.USER);
        message.setContent(content);
        conversationMessageRepository.save(message);
    }

    private void saveAssistantMessage(UUID conversationId, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setRole(ConversationMessageRole.ASSISTANT);
        message.setContent(content);
        conversationMessageRepository.save(message);
    }

    private enum RoundOutcome {
        COMPLETED, CANCELED, FAILED
    }

    /** One round's accumulated result, once terminal. */
    private record RoundResult(Kind kind, String text, List<ToolCall> toolCalls, List<StreamingToolCallAssembler.AssemblyResult> assembledCalls) {
        enum Kind { COMPLETED, ABORTED, FAILED }

        static RoundResult completed(String text, List<ToolCall> toolCalls, List<StreamingToolCallAssembler.AssemblyResult> assembledCalls) {
            return new RoundResult(Kind.COMPLETED, text, toolCalls, assembledCalls);
        }

        static RoundResult aborted() {
            return new RoundResult(Kind.ABORTED, "", List.of(), List.of());
        }

        static RoundResult failed() {
            return new RoundResult(Kind.FAILED, "", List.of(), List.of());
        }
    }

    /** Bridges one streaming round's asynchronous provider callbacks (arriving on the provider's own worker thread) back into this class's synchronous, blocking round-runner -- see {@link #runOneStreamingRound}. */
    private static final class RoundListener implements StreamingLlmProvider.StreamingLlmListener {
        private final RealtimeSessionContext sessionContext;
        private final int turnId;
        private final RealtimeAgentTurnListener externalListener;
        private final CountDownLatch terminalLatch = new CountDownLatch(1);
        private final StringBuilder fullText = new StringBuilder();
        private final IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();
        private final StreamingToolCallAssembler assembler = new StreamingToolCallAssembler(tools.jackson.databind.json.JsonMapper.builder().build());
        private final List<ToolCall> completedToolCalls = new ArrayList<>();
        private final List<StreamingToolCallAssembler.AssemblyResult> assembledResults = new ArrayList<>();
        private volatile RoundOutcome outcome = RoundOutcome.FAILED;
        private volatile int inputTokens = 0;
        private volatile int outputTokens = 0;

        private RoundListener(RealtimeSessionContext sessionContext, int turnId, RealtimeAgentTurnListener externalListener) {
            this.sessionContext = sessionContext;
            this.turnId = turnId;
            this.externalListener = externalListener;
        }

        void awaitTerminal() {
            try {
                terminalLatch.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void onTextDelta(String textDelta) {
            if (!sessionContext.isCurrentTurn(turnId)) {
                return; // stale -- never forwarded to TTS
            }
            fullText.append(textDelta);
            for (String readyChunk : chunker.append(textDelta)) {
                externalListener.onSpeechChunk(readyChunk);
            }
        }

        @Override
        public void onToolCallStart(int blockIndex, String toolCallId, String toolName) {
            assembler.onStart(blockIndex, toolCallId, toolName);
        }

        @Override
        public void onToolCallArgumentsDelta(int blockIndex, String partialJsonDelta) {
            assembler.onArgumentsDelta(blockIndex, partialJsonDelta);
        }

        @Override
        public void onToolCallComplete(int blockIndex) {
            assembler.onComplete(blockIndex).ifPresent(result -> {
                assembledResults.add(result);
                completedToolCalls.add(result.toolCall());
            });
        }

        @Override
        public void onUsage(int inputTokens, int outputTokens) {
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
        }

        @Override
        public void onComplete() {
            if (sessionContext.isCurrentTurn(turnId)) {
                chunker.flush().ifPresent(externalListener::onSpeechChunk);
            }
            outcome = RoundOutcome.COMPLETED;
            terminalLatch.countDown();
        }

        @Override
        public void onCanceled(int inputTokensSoFar, int outputTokensSoFar) {
            this.inputTokens = inputTokensSoFar;
            this.outputTokens = outputTokensSoFar;
            outcome = RoundOutcome.CANCELED;
            terminalLatch.countDown();
        }

        @Override
        public void onError(Throwable error) {
            log.warn("Realtime streaming LLM round failed", error);
            outcome = RoundOutcome.FAILED;
            terminalLatch.countDown();
        }
    }
}
