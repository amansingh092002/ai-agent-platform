package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.approval.ApprovalService;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationContextBuilder;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.llm.LlmCompletionRequest;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.StreamingLlmProvider;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import com.aiagent.platform.llm.UsageRequestStatus;
import com.aiagent.platform.tool.AgentToolLoopLimitExceededException;
import com.aiagent.platform.tool.AgentToolRepository;
import com.aiagent.platform.tool.Tool;
import com.aiagent.platform.tool.ToolCallResolver;
import com.aiagent.platform.tool.ToolCategory;
import com.aiagent.platform.tool.ToolExecutionContext;
import com.aiagent.platform.tool.ToolExecutionOutcome;
import com.aiagent.platform.tool.ToolExecutor;
import com.aiagent.platform.tool.ToolMetadata;
import com.aiagent.platform.tool.ToolPolicyEngine;
import com.aiagent.platform.tool.ToolRegistry;
import com.aiagent.platform.tool.ToolRiskLevel;
import com.aiagent.platform.voice.PendingTransferRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.JsonNode;

/**
 * Covers the phase's core streaming-turn requirements: text-only response, tool call, multiple
 * tool calls, multi-round streaming, final response -- driven entirely by a scripted, in-process
 * fake {@link StreamingLlmProvider} (never a real network call, per the phase's "no real external
 * provider calls" testing requirement) that invokes listener callbacks synchronously, keeping
 * these tests fast and fully deterministic.
 */
class RealtimeAgentTurnTest {

    private AgentRepository agentRepository;
    private ConversationRepository conversationRepository;
    private ConversationMessageRepository conversationMessageRepository;
    private ConversationContextBuilder contextBuilder;
    private ToolExecutor toolExecutor;
    private AgentToolRepository agentToolRepository;
    private ToolRegistry toolRegistry;
    private ApprovalService approvalService;
    private LlmUsageGuard llmUsageGuard;
    private PendingTransferRegistry pendingTransferRegistry;
    private Agent agent;
    private Conversation conversation;
    private RecordingListener listener;

    @BeforeEach
    void setUp() {
        agentRepository = mock(AgentRepository.class);
        conversationRepository = mock(ConversationRepository.class);
        conversationMessageRepository = mock(ConversationMessageRepository.class);
        contextBuilder = mock(ConversationContextBuilder.class);
        toolExecutor = mock(ToolExecutor.class);
        agentToolRepository = mock(AgentToolRepository.class);
        toolRegistry = new ToolRegistry(List.of(fakeTool("check_availability", ToolRiskLevel.LOW_RISK)));
        approvalService = mock(ApprovalService.class);
        llmUsageGuard = mock(LlmUsageGuard.class);
        pendingTransferRegistry = new PendingTransferRegistry();
        listener = new RecordingListener();

        agent = new Agent();
        org.springframework.test.util.ReflectionTestUtils.setField(agent, "id", UUID.randomUUID());
        agent.setOrganizationId(UUID.randomUUID());
        agent.setName("Realtime Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);

        conversation = new Conversation();
        org.springframework.test.util.ReflectionTestUtils.setField(conversation, "id", UUID.randomUUID());
        conversation.setOrganizationId(agent.getOrganizationId());
        conversation.setAgentId(agent.getId());
        conversation.setVisitorId("voice:+15551234567");
        conversation.setStatus(ConversationStatus.ACTIVE);

        when(agentRepository.findById(agent.getId())).thenReturn(java.util.Optional.of(agent));
        when(conversationRepository.findByIdAndAgentId(conversation.getId(), agent.getId())).thenReturn(java.util.Optional.of(conversation));
        when(contextBuilder.loadHistory(conversation.getId())).thenReturn(List.of());
        when(contextBuilder.buildMemoryContext(any(), any())).thenReturn(null);
        when(contextBuilder.buildKnowledgeContext(any(), any())).thenReturn(null);
        when(agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId())).thenReturn(List.of());

        LlmUsageGuard.ReservedRequest reservation = new LlmUsageGuard.ReservedRequest(agent, UUID.randomUUID());
        when(llmUsageGuard.reserveForStreamingCompletion(agent.getOrganizationId(), agent.getId())).thenReturn(reservation);
    }

    private Tool fakeTool(String name, ToolRiskLevel riskLevel) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, riskLevel, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{\"available\":true}");
            }
        };
    }

    private void agentHasToolEnabled(String toolName) {
        var agentTool = new com.aiagent.platform.tool.AgentTool();
        agentTool.setAgentId(agent.getId());
        agentTool.setToolName(toolName);
        agentTool.setEnabled(true);
        when(agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId())).thenReturn(List.of(agentTool));
    }

    private RealtimeAgentTurn turn(List<Consumer<StreamingLlmProvider.StreamingLlmListener>> scripts) {
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver toolCallResolver = new ToolCallResolver(toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(invocation -> new SimpleTransactionStatus());
        ScriptedStreamingLlmProvider provider = new ScriptedStreamingLlmProvider(scripts);
        return new RealtimeAgentTurn(
                agentRepository, conversationRepository, conversationMessageRepository, contextBuilder, toolCallResolver,
                approvalService, llmUsageGuard, pendingTransferRegistry, List.of(provider),
                com.aiagent.platform.router.ModelRouterTestSupport.fixedModeOnlyStreamingRouter(), transactionManager);
    }

    private RealtimeSessionContext context() {
        RealtimeAudioTransport transport = mock(RealtimeAudioTransport.class);
        RealtimeSessionContext ctx = new RealtimeSessionContext(UUID.randomUUID(), agent.getOrganizationId(), agent.getId(), "CA1", transport);
        ctx.setConversationId(conversation.getId());
        return ctx;
    }

    @Test
    void aTextOnlyResponseStreamsSpeechChunksAndCompletes() {
        RealtimeAgentTurn agentTurn = turn(List.of(l -> {
            l.onTextDelta("Sure, ");
            l.onTextDelta("Saturday works.");
            l.onUsage(10, 5);
            l.onComplete();
        }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Book me Saturday", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.COMPLETED);
        assertThat(result.finalText()).isEqualTo("Sure, Saturday works.");
        assertThat(listener.speechChunks()).isNotEmpty();
        verify(llmUsageGuard).finalizeStreamingCompletion(any(), eq(LlmProviderType.ANTHROPIC), eq("claude-sonnet-5"), eq(10), eq(5), eq(15), eq(UsageRequestStatus.SUCCESS));
        verify(conversationMessageRepository, times(2)).save(any(ConversationMessage.class));
    }

    @Test
    void aSingleToolCallExecutesThenTheSecondRoundProducesTheFinalAnswer() {
        agentHasToolEnabled("check_availability");
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("toolu_1", "check_availability", "{\"available\":true}"));

        RealtimeAgentTurn agentTurn = turn(List.of(
                l -> {
                    l.onTextDelta("Let me check.");
                    l.onToolCallStart(0, "toolu_1", "check_availability");
                    l.onToolCallArgumentsDelta(0, "{\"date\":\"2026-01-01\"}");
                    l.onToolCallComplete(0);
                    l.onUsage(10, 5);
                    l.onComplete();
                },
                l -> {
                    l.onTextDelta("Saturday at 2 PM is available.");
                    l.onUsage(20, 8);
                    l.onComplete();
                }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Is Saturday free?", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.COMPLETED);
        // The first round's own preamble text ("Let me check.") is legitimately part of what was
        // actually spoken and is correctly accumulated alongside the final round's answer.
        assertThat(result.finalText()).isEqualTo("Let me check.Saturday at 2 PM is available.");
        assertThat(listener.toolsExecuting()).containsExactly("check_availability");
        verify(toolExecutor).execute(any(), any());
        verify(llmUsageGuard, times(2)).finalizeStreamingCompletion(any(), any(), any(), anyInt(), anyInt(), anyInt(), eq(UsageRequestStatus.SUCCESS));
    }

    @Test
    void multipleToolCallsInOneRoundAreAllExecutedBeforeTheNextRound() {
        agentHasToolEnabled("check_availability");
        when(toolExecutor.execute(any(), any()))
                .thenReturn(ToolResult.success("toolu_1", "check_availability", "{}"))
                .thenReturn(ToolResult.success("toolu_2", "check_availability", "{}"));

        RealtimeAgentTurn agentTurn = turn(List.of(
                l -> {
                    l.onToolCallStart(0, "toolu_1", "check_availability");
                    l.onToolCallComplete(0);
                    l.onToolCallStart(1, "toolu_2", "check_availability");
                    l.onToolCallComplete(1);
                    l.onUsage(10, 5);
                    l.onComplete();
                },
                l -> {
                    l.onTextDelta("Both slots checked.");
                    l.onUsage(15, 6);
                    l.onComplete();
                }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Check two dates", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.COMPLETED);
        verify(toolExecutor, times(2)).execute(any(), any());
    }

    @Test
    void aMalformedToolCallIsFailedWithoutEverInvokingTheExecutor() {
        agentHasToolEnabled("check_availability");

        RealtimeAgentTurn agentTurn = turn(List.of(
                l -> {
                    l.onToolCallStart(0, "toolu_1", "check_availability");
                    l.onToolCallArgumentsDelta(0, "{not valid json");
                    l.onToolCallComplete(0);
                    l.onUsage(10, 5);
                    l.onComplete();
                },
                l -> {
                    l.onTextDelta("I could not check that, but I noted your request.");
                    l.onUsage(12, 6);
                    l.onComplete();
                }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Check availability", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.COMPLETED);
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void aToolRequiringApprovalPausesAndPersistsOnlyTheUserMessage() {
        var highRiskTool = fakeTool("book_appointment", ToolRiskLevel.HIGH_RISK);
        toolRegistry = new ToolRegistry(List.of(highRiskTool));
        agentHasToolEnabled("book_appointment");
        when(approvalService.createApprovalRequest(any())).thenReturn(UUID.randomUUID());

        RealtimeAgentTurn agentTurn = turn(List.of(l -> {
            l.onToolCallStart(0, "toolu_1", "book_appointment");
            l.onToolCallComplete(0);
            l.onUsage(10, 5);
            l.onComplete();
        }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Book my appointment", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.APPROVAL_REQUIRED);
        assertThat(result.approvalId()).isNotNull();
        verify(conversationMessageRepository, times(1)).save(any(ConversationMessage.class));
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void aTransferToHumanDuringAToolCallStopsTheTurnImmediately() {
        agentHasToolEnabled("transfer_to_human");
        toolRegistry = new ToolRegistry(List.of(fakeTool("transfer_to_human", ToolRiskLevel.LOW_RISK)));
        when(toolExecutor.execute(any(), any())).thenAnswer(invocation -> {
            pendingTransferRegistry.requestTransfer(conversation.getId(), "Customer requested a human");
            return ToolResult.success("toolu_1", "transfer_to_human", "{}");
        });

        RealtimeAgentTurn agentTurn = turn(List.of(l -> {
            l.onToolCallStart(0, "toolu_1", "transfer_to_human");
            l.onToolCallComplete(0);
            l.onUsage(10, 5);
            l.onComplete();
        }));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Get me a human", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.TRANSFER);
        assertThat(result.transferReason()).isEqualTo("Customer requested a human");
    }

    @Test
    void noStreamingProviderRegisteredForTheAgentsConfiguredProviderRequestsFallback() {
        agent.setProvider(LlmProviderType.OPENAI); // only an ANTHROPIC-typed fake provider is registered below
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver toolCallResolver = new ToolCallResolver(toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        ScriptedStreamingLlmProvider onlyAnthropic = new ScriptedStreamingLlmProvider(List.of());
        RealtimeAgentTurn agentTurn = new RealtimeAgentTurn(
                agentRepository, conversationRepository, conversationMessageRepository, contextBuilder, toolCallResolver,
                approvalService, llmUsageGuard, pendingTransferRegistry, List.of(onlyAnthropic),
                com.aiagent.platform.router.ModelRouterTestSupport.fixedModeOnlyStreamingRouter(), transactionManager);
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Hello", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.FALLBACK_REQUIRED);
    }

    @Test
    void aFirstRoundProviderErrorWithNothingSpokenYetRequestsFallback() {
        RealtimeAgentTurn agentTurn = turn(List.of(l -> l.onError(new RuntimeException("boom"))));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Hello", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.FALLBACK_REQUIRED);
        verify(conversationMessageRepository, never()).save(any());
    }

    @Test
    void aSecondRoundProviderErrorAfterSomeTextWasAlreadySpokenDegradesGracefullyInstead() {
        agentHasToolEnabled("check_availability");
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("toolu_1", "check_availability", "{}"));
        RealtimeAgentTurn agentTurn = turn(List.of(
                l -> {
                    l.onTextDelta("Let me check that.");
                    l.onToolCallStart(0, "toolu_1", "check_availability");
                    l.onToolCallComplete(0);
                    l.onUsage(10, 5);
                    l.onComplete();
                },
                l -> l.onError(new RuntimeException("network dropped"))));
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Check availability", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.FAILED);
        assertThat(result.finalText()).isNotBlank();
        verify(conversationMessageRepository, never()).save(any());
    }

    @Test
    void aQuotaExhaustedReservationFailureOnTheFirstRoundRequestsFallbackRatherThanThrowing() {
        when(llmUsageGuard.reserveForStreamingCompletion(agent.getOrganizationId(), agent.getId()))
                .thenThrow(new com.aiagent.platform.llm.LlmQuotaExceededException(com.aiagent.platform.llm.LlmQuotaExceededReason.MONTHLY_TOKEN_LIMIT));
        RealtimeAgentTurn agentTurn = turn(List.of());
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Hello", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.FALLBACK_REQUIRED);
        verify(llmUsageGuard, never()).finalizeStreamingCompletion(any(), any(), any(), anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    void interruptingWhileATooLIsExecutingLetsItFinishAndDiscardsTheStaleResultAfterward() {
        agentHasToolEnabled("check_availability");
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();
        // The tool "runs" and, mid-execution, a barge-in bumps the turn version -- simulating the
        // exact race the phase describes: the tool must still be allowed to finish for real.
        when(toolExecutor.execute(any(), any())).thenAnswer(invocation -> {
            context.beginNewTurn(); // barge-in happens WHILE the tool is in flight
            return ToolResult.success("toolu_1", "check_availability", "{\"available\":true}");
        });
        RealtimeAgentTurn agentTurn = turn(List.of(l -> {
            l.onToolCallStart(0, "toolu_1", "check_availability");
            l.onToolCallComplete(0);
            l.onUsage(10, 5);
            l.onComplete();
        }));

        RealtimeAgentTurnResult result = agentTurn.run(context, turnId, "Is Saturday free?", listener);

        assertThat(result.kind()).isEqualTo(RealtimeAgentTurnResult.Kind.ABORTED_STALE);
        verify(toolExecutor).execute(any(), any()); // the tool call was NOT skipped/rolled back -- it ran to completion
        verify(conversationMessageRepository, never()).save(any()); // nothing spoken/persisted for the now-stale turn
    }

    @Test
    void memoryAndKnowledgeContextAreIncludedInTheSystemPromptSentToTheStreamingProvider() {
        when(contextBuilder.buildMemoryContext(any(), any())).thenReturn("The caller's name is Priya.");
        when(contextBuilder.buildKnowledgeContext(any(), any())).thenReturn("The clinic is open 9am-5pm Monday-Friday.");
        ScriptedStreamingLlmProvider capturingProvider = new ScriptedStreamingLlmProvider(List.of(l -> {
            l.onTextDelta("Hello.");
            l.onUsage(10, 5);
            l.onComplete();
        }));
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver toolCallResolver = new ToolCallResolver(toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        RealtimeAgentTurn agentTurn = new RealtimeAgentTurn(
                agentRepository, conversationRepository, conversationMessageRepository, contextBuilder, toolCallResolver,
                approvalService, llmUsageGuard, pendingTransferRegistry, List.of(capturingProvider),
                com.aiagent.platform.router.ModelRouterTestSupport.fixedModeOnlyStreamingRouter(), transactionManager);
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        agentTurn.run(context, turnId, "What are your hours?", listener);

        assertThat(capturingProvider.lastRequest.systemPrompt())
                .contains("You are helpful.")
                .contains("MEMORY CONTEXT").contains("The caller's name is Priya.")
                .contains("KNOWLEDGE CONTEXT").contains("The clinic is open 9am-5pm Monday-Friday.");
    }

    @Test
    void exhaustingMaxLoopIterationsThrowsRatherThanReturningAHalfFinishedAnswer() {
        agentHasToolEnabled("check_availability");
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("toolu_x", "check_availability", "{}"));
        List<Consumer<StreamingLlmProvider.StreamingLlmListener>> infiniteToolCalls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            infiniteToolCalls.add(l -> {
                l.onToolCallStart(0, "toolu_x", "check_availability");
                l.onToolCallComplete(0);
                l.onUsage(1, 1);
                l.onComplete();
            });
        }
        RealtimeAgentTurn agentTurn = turn(infiniteToolCalls);
        RealtimeSessionContext context = context();
        int turnId = context.beginNewTurn();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> agentTurn.run(context, turnId, "Loop forever", listener))
                .isInstanceOf(AgentToolLoopLimitExceededException.class);
    }

    private static final class RecordingListener implements RealtimeAgentTurnListener {
        private final List<String> speechChunks = new ArrayList<>();
        private final List<String> toolsExecuting = new ArrayList<>();

        @Override
        public void onSpeechChunk(String chunk) {
            speechChunks.add(chunk);
        }

        @Override
        public void onToolExecuting(String toolName) {
            toolsExecuting.add(toolName);
        }

        List<String> speechChunks() {
            return speechChunks;
        }

        List<String> toolsExecuting() {
            return toolsExecuting;
        }
    }

    private static final class ScriptedStreamingLlmProvider implements StreamingLlmProvider {
        private final List<Consumer<StreamingLlmListener>> scripts;
        private int callIndex = 0;
        private volatile LlmCompletionRequest lastRequest;

        private ScriptedStreamingLlmProvider(List<Consumer<StreamingLlmListener>> scripts) {
            this.scripts = scripts;
        }

        @Override
        public LlmProviderType getProviderType() {
            return LlmProviderType.ANTHROPIC;
        }

        @Override
        public StreamingHandle startGeneration(LlmCompletionRequest request, StreamingLlmListener listener) {
            lastRequest = request;
            if (callIndex >= scripts.size()) {
                listener.onError(new IllegalStateException("No more scripted rounds configured"));
                return () -> { };
            }
            scripts.get(callIndex++).accept(listener);
            return () -> { };
        }
    }
}
