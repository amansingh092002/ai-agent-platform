package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;

/**
 * Plain unit test -- no Spring context. {@link LlmUsageGuard}/{@link ToolExecutor}/{@link
 * AgentToolRepository} are Mockito mocks; {@link ToolRegistry}/{@link ToolPolicyEngine} are real,
 * seeded with small fake {@link Tool}s, since the loop's own behavior (not the registry's or the
 * policy engine's own resolution logic, each separately tested) is under test here. The default
 * fake tool is {@code LOW_RISK} (-&gt; {@code AUTO_EXECUTE} by default), matching every
 * pre-Phase-E test's expectations unchanged; a second, {@code HIGH_RISK} fake tool is used
 * specifically for the new pause/resume tests.
 */
class AgentRuntimeTest {

    private LlmUsageGuard llmUsageGuard;
    private ToolExecutor toolExecutor;
    private AgentToolRepository agentToolRepository;
    private ToolRegistry toolRegistry;
    private ToolPolicyEngine toolPolicyEngine;
    private Agent agent;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        llmUsageGuard = mock(LlmUsageGuard.class);
        toolExecutor = mock(ToolExecutor.class);
        agentToolRepository = mock(AgentToolRepository.class);
        toolRegistry = new ToolRegistry(List.of(
                fakeTool("search_knowledge_base", ToolRiskLevel.LOW_RISK), fakeTool("book_appointment", ToolRiskLevel.HIGH_RISK)));
        toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);

        agent = new Agent();
        agent.setOrganizationId(UUID.randomUUID());
        agent.setName("Test Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);

        conversation = new Conversation();
        conversation.setOrganizationId(agent.getOrganizationId());
        conversation.setAgentId(agent.getId());
        conversation.setVisitorId("visitor-1");
        conversation.setStatus(ConversationStatus.ACTIVE);

        when(agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId())).thenReturn(List.of());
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
                return ToolExecutionOutcome.success("{}");
            }
        };
    }

    private AgentRuntime runtime(int maxIterations, int maxToolCalls) {
        ToolCallResolver toolCallResolver = new ToolCallResolver(
                toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository,
                com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), maxToolCalls, maxIterations);
        return new AgentRuntime(llmUsageGuard, toolCallResolver, com.aiagent.platform.router.ModelRouterTestSupport.fixedModeOnlyRouter());
    }

    private void agentHasToolEnabled(String toolName) {
        agentHasToolsEnabled(toolName);
    }

    private void agentHasToolsEnabled(String... toolNames) {
        List<AgentTool> agentTools = List.of(toolNames).stream().map(name -> {
            AgentTool agentTool = new AgentTool();
            agentTool.setAgentId(agent.getId());
            agentTool.setToolName(name);
            agentTool.setEnabled(true);
            return agentTool;
        }).toList();
        when(agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId())).thenReturn(agentTools);
    }

    private void agentHasToolPolicy(String toolName, ToolExecutionPolicy policy) {
        when(agentToolRepository.findByAgentIdAndToolName(agent.getId(), toolName)).thenAnswer(invocation -> {
            AgentTool agentTool = new AgentTool();
            agentTool.setAgentId(agent.getId());
            agentTool.setToolName(toolName);
            agentTool.setEnabled(true);
            agentTool.setPolicy(policy);
            return java.util.Optional.of(agentTool);
        });
    }

    private LlmCompletionResponse textResponse(String text) {
        return new LlmCompletionResponse(text, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    private LlmCompletionResponse toolCallResponse(ToolCall... calls) {
        return new LlmCompletionResponse("", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of(), List.of(calls));
    }

    @Test
    void agentWithNoEnabledToolsGetsNoneOfferedAndReturnsTheFirstTextResponse() {
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Hello!"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("Hello!");
        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(eq(agent.getOrganizationId()), eq(agent.getId()), anyList(), any(), any(), toolsCaptor.capture(), any());
        assertThat(toolsCaptor.getValue()).isEmpty();
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void agentIsOfferedOnlyItsOwnEnabledTools() {
        agentHasToolEnabled("search_knowledge_base");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Hello!"));

        runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(any(), any(), anyList(), any(), any(), toolsCaptor.capture(), any());
        assertThat(toolsCaptor.getValue()).extracting(ToolDefinition::name).containsExactly("search_knowledge_base");
    }

    @Test
    void aToolEnabledButNoLongerRegisteredIsSilentlyExcludedRatherThanOfferedBroken() {
        agentHasToolEnabled("some_removed_tool");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Hello!"));

        runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(any(), any(), anyList(), any(), any(), toolsCaptor.capture(), any());
        assertThat(toolsCaptor.getValue()).isEmpty();
    }

    @Test
    void aToolCallForARegisteredButNotEnabledToolIsRejectedWithoutEverInvokingIt() {
        // No agentHasToolEnabled(...) call -- "search_knowledge_base" is registered in toolRegistry
        // but never enabled for this agent, unlike an unregistered name (ToolExecutor's own concern).
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("I can't do that."));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.response().text()).isEqualTo("I can't do that.");
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void aToolCallForARegisteredButNotEnabledToolIsRejectedWithoutRequiringApproval() {
        ToolCall call = new ToolCall("call-1", "book_appointment", "{\"x\":\"y\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("I can't do that."));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("I can't do that.");
    }

    @Test
    void oneToolCallIsExecutedThenTheLoopContinuesToAFinalAnswer() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"refunds\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Refunds are allowed within 30 days."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{\"results\":[]}"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.response().text()).isEqualTo("Refunds are allowed within 30 days.");
        verify(toolExecutor, times(1)).execute(eq(call), any());
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any());
    }

    @Test
    void theSecondLlmCallIncludesTheAssistantToolCallAndItsResultInTheMessageHistory() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"refunds\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Final answer."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{\"results\":[]}"));

        runtime(5, 5).execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "What is your refund policy?")), null, null);

        ArgumentCaptor<List<LlmMessage>> messagesCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), messagesCaptor.capture(), any(), any(), anyList(), any());
        List<LlmMessage> secondCallMessages = messagesCaptor.getAllValues().get(1);

        assertThat(secondCallMessages).hasSize(3); // original user message + assistant tool-call turn + tool-result turn
        assertThat(secondCallMessages.get(1).role()).isEqualTo(LlmMessageRole.ASSISTANT);
        assertThat(secondCallMessages.get(1).hasToolCalls()).isTrue();
        assertThat(secondCallMessages.get(2).role()).isEqualTo(LlmMessageRole.TOOL);
        assertThat(secondCallMessages.get(2).toolResult().toolCallId()).isEqualTo("call-1");
    }

    @Test
    void multipleToolCallsInOneResponseAreAllExecutedBeforeTheNextRound() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall first = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        ToolCall second = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"b\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(first, second))
                .thenReturn(textResponse("Done."));
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("x", "search_knowledge_base", "{}"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.response().text()).isEqualTo("Done.");
        verify(toolExecutor, times(1)).execute(eq(first), any());
        verify(toolExecutor, times(1)).execute(eq(second), any());
    }

    @Test
    void toolFailureFollowedByAFinalResponseStillReturnsCleanly() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("I couldn't find anything, but here's what I know..."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.failure("call-1", "search_knowledge_base", "Knowledge search failed"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.response().text()).isEqualTo("I couldn't find anything, but here's what I know...");
    }

    @Test
    void maximumLoopIterationsThrowsWhenTheModelNeverStopsRequestingTools() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(toolCallResponse(call));
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        assertThatThrownBy(() -> runtime(3, 10).execute(agent, conversation, List.of(), null, null))
                .isInstanceOf(AgentToolLoopLimitExceededException.class);
        verify(llmUsageGuard, times(3)).executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any());
    }

    @Test
    void maximumToolCallsPerRequestStopsExecutingFurtherToolsWithoutInvokingThem() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall first = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        ToolCall second = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"b\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(first, second))
                .thenReturn(textResponse("Done despite the limit."));
        when(toolExecutor.execute(eq(first), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        AgentRuntimeResult result = runtime(5, 1).execute(agent, conversation, List.of(), null, null);

        assertThat(result.response().text()).isEqualTo("Done despite the limit.");
        verify(toolExecutor, times(1)).execute(eq(first), any());
        verify(toolExecutor, never()).execute(eq(second), any());
    }

    @Test
    void onceTheToolCallBudgetIsExhaustedNoFurtherToolsAreOfferedToTheModel() {
        agentHasToolEnabled("search_knowledge_base");
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Final."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        runtime(5, 1).execute(agent, conversation, List.of(), null, null);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), anyList(), any(), any(), toolsCaptor.capture(), any());
        assertThat(toolsCaptor.getAllValues().get(0)).isNotEmpty();
        assertThat(toolsCaptor.getAllValues().get(1)).isEmpty();
    }

    // ---- Human-in-the-loop: pause ----

    @Test
    void aHighRiskToolWithDefaultPolicyPausesAndReturnsAPendingApprovalWithoutEverInvokingTheExecutor() {
        agentHasToolEnabled("book_appointment");
        ToolCall call = new ToolCall("call-1", "book_appointment", "{\"startTime\":\"2027-01-01T10:00:00Z\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(toolCallResponse(call));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isTrue();
        PendingApproval pending = result.pendingApproval();
        assertThat(pending.organizationId()).isEqualTo(agent.getOrganizationId());
        assertThat(pending.agentId()).isEqualTo(agent.getId());
        assertThat(pending.conversationId()).isEqualTo(conversation.getId());
        assertThat(pending.toolCall()).isEqualTo(call);
        assertThat(pending.remainingToolCalls()).isEmpty();
        assertThat(pending.toolCallsExecutedSoFar()).isZero();
        assertThat(pending.loopIterationSoFar()).isEqualTo(1);
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void anExplicitAgentPolicyOverrideCanForceApprovalForAnOtherwiseLowRiskTool() {
        agentHasToolEnabled("search_knowledge_base");
        agentHasToolPolicy("search_knowledge_base", ToolExecutionPolicy.REQUIRE_APPROVAL);
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(toolCallResponse(call));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isTrue();
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void anExplicitDenyPolicyProducesASafeFailureAndTheLoopStillFinalizes() {
        agentHasToolEnabled("book_appointment");
        agentHasToolPolicy("book_appointment", ToolExecutionPolicy.DENY);
        ToolCall call = new ToolCall("call-1", "book_appointment", "{\"x\":\"y\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("I'm not able to do that."));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("I'm not able to do that.");
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void anAutoExecutePolicyOverrideLetsAnOtherwiseHighRiskToolRunImmediately() {
        agentHasToolEnabled("book_appointment");
        agentHasToolPolicy("book_appointment", ToolExecutionPolicy.AUTO_EXECUTE);
        ToolCall call = new ToolCall("call-1", "book_appointment", "{\"x\":\"y\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Booked."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "book_appointment", "{}"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("Booked.");
        verify(toolExecutor, times(1)).execute(eq(call), any());
    }

    @Test
    void whenTheApprovalRequiredCallIsNotTheFirstOneEarlierCallsInTheSameResponseAreExecutedFirst() {
        agentHasToolsEnabled("search_knowledge_base", "book_appointment");
        ToolCall first = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        ToolCall second = new ToolCall("call-2", "book_appointment", "{\"x\":\"y\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(toolCallResponse(first, second));
        when(toolExecutor.execute(eq(first), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isTrue();
        assertThat(result.pendingApproval().toolCall()).isEqualTo(second);
        verify(toolExecutor, times(1)).execute(eq(first), any());
        verify(toolExecutor, never()).execute(eq(second), any());
        // the earlier call's result is already folded into the checkpointed working messages
        assertThat(result.pendingApproval().workingMessages()).anySatisfy(
                message -> assertThat(message.toolResult() != null && "call-1".equals(message.toolResult().toolCallId())).isTrue());
    }

    @Test
    void siblingToolCallsAfterTheApprovalRequiredOneAreCarriedForwardAsRemaining() {
        agentHasToolsEnabled("book_appointment", "search_knowledge_base");
        ToolCall first = new ToolCall("call-1", "book_appointment", "{\"x\":\"y\"}");
        ToolCall second = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"a\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(toolCallResponse(first, second));

        AgentRuntimeResult result = runtime(5, 5).execute(agent, conversation, List.of(), null, null);

        assertThat(result.isPendingApproval()).isTrue();
        assertThat(result.pendingApproval().toolCall()).isEqualTo(first);
        assertThat(result.pendingApproval().remainingToolCalls()).containsExactly(second);
        verify(toolExecutor, never()).execute(any(), any());
    }

    // ---- Human-in-the-loop: resume ----

    @Test
    void resumingWithAnApprovedResultContinuesTheLoopToAFinalAnswer() {
        ToolResult approvedResult = ToolResult.success("call-1", "book_appointment", "{\"appointmentId\":\"abc\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Your appointment is booked."));

        AgentRuntimeResult result = runtime(5, 5).resume(
                agent, conversation, new java.util.ArrayList<>(List.of(new LlmMessage(LlmMessageRole.USER, "book me"))),
                null, null, approvedResult, List.of(), 0, 0);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("Your appointment is booked.");
        ArgumentCaptor<List<LlmMessage>> messagesCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(any(), any(), messagesCaptor.capture(), any(), any(), anyList(), any());
        assertThat(messagesCaptor.getValue()).hasSize(2); // original user message + the resolved tool-result turn
        assertThat(messagesCaptor.getValue().get(1).toolResult()).isEqualTo(approvedResult);
    }

    @Test
    void resumingWithARejectedResultStillLetsTheModelProduceAFinalAnswer() {
        ToolResult rejectedResult = ToolResult.failure("call-1", "book_appointment", "This action was not approved.");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(textResponse("Sorry, I wasn't able to book that for you."));

        AgentRuntimeResult result = runtime(5, 5).resume(
                agent, conversation, new java.util.ArrayList<>(), null, null, rejectedResult, List.of(), 0, 0);

        assertThat(result.response().text()).isEqualTo("Sorry, I wasn't able to book that for you.");
    }

    @Test
    void resumingProcessesRemainingSiblingCallsBeforeCallingTheModelAgain() {
        agentHasToolEnabled("search_knowledge_base");
        ToolResult approvedResult = ToolResult.success("call-1", "book_appointment", "{}");
        ToolCall remaining = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"a\"}");
        when(toolExecutor.execute(eq(remaining), any())).thenReturn(ToolResult.success("call-2", "search_knowledge_base", "{}"));
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Done."));

        AgentRuntimeResult result = runtime(5, 5).resume(
                agent, conversation, new java.util.ArrayList<>(), null, null, approvedResult, List.of(remaining), 0, 0);

        assertThat(result.response().text()).isEqualTo("Done.");
        verify(toolExecutor, times(1)).execute(eq(remaining), any());
    }

    @Test
    void resumingWhenARemainingSiblingCallAlsoRequiresApprovalPausesAgain() {
        agentHasToolEnabled("book_appointment");
        ToolResult approvedResult = ToolResult.success("call-1", "search_knowledge_base", "{}");
        ToolCall remaining = new ToolCall("call-2", "book_appointment", "{\"x\":\"y\"}");

        AgentRuntimeResult result = runtime(5, 5).resume(
                agent, conversation, new java.util.ArrayList<>(), null, null, approvedResult, List.of(remaining), 0, 0);

        assertThat(result.isPendingApproval()).isTrue();
        assertThat(result.pendingApproval().toolCall()).isEqualTo(remaining);
        verify(toolExecutor, never()).execute(any(), any());
        verify(llmUsageGuard, never()).executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any());
    }

    @Test
    void resumeRevalidatesAvailableToolsFreshRatherThanTrustingAnyCheckpointedList() {
        // The agent's enablement changed to include search_knowledge_base AFTER the original pause;
        // resume() must reflect that live state (via agentToolRepository), never a stale snapshot.
        agentHasToolEnabled("search_knowledge_base");
        ToolResult approvedResult = ToolResult.success("call-1", "book_appointment", "{}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(textResponse("Done."));

        runtime(5, 5).resume(agent, conversation, new java.util.ArrayList<>(), null, null, approvedResult, List.of(), 0, 0);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(any(), any(), anyList(), any(), any(), toolsCaptor.capture(), any());
        assertThat(toolsCaptor.getValue()).extracting(ToolDefinition::name).containsExactly("search_knowledge_base");
    }
}
