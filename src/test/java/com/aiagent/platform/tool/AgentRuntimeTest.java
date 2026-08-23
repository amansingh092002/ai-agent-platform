package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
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
import com.aiagent.platform.knowledge.AgentKnowledgeBase;
import com.aiagent.platform.knowledge.AgentKnowledgeBaseRepository;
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
 * AgentKnowledgeBaseRepository} are Mockito mocks; {@link ToolRegistry} is real, seeded with a
 * small fake {@link Tool}, since the loop's own behavior (not the registry's) is under test here.
 */
class AgentRuntimeTest {

    private LlmUsageGuard llmUsageGuard;
    private ToolExecutor toolExecutor;
    private AgentKnowledgeBaseRepository agentKnowledgeBaseRepository;
    private ToolRegistry toolRegistry;
    private Agent agent;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        llmUsageGuard = mock(LlmUsageGuard.class);
        toolExecutor = mock(ToolExecutor.class);
        agentKnowledgeBaseRepository = mock(AgentKnowledgeBaseRepository.class);
        toolRegistry = new ToolRegistry(List.of(fakeTool("search_knowledge_base")));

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
    }

    private Tool fakeTool(String name) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{}");
            }
        };
    }

    private AgentRuntime runtime(int maxIterations, int maxToolCalls) {
        return new AgentRuntime(llmUsageGuard, toolRegistry, toolExecutor, agentKnowledgeBaseRepository, maxIterations, maxToolCalls);
    }

    private void agentHasAttachedKnowledgeBase() {
        when(agentKnowledgeBaseRepository.findByAgentId(agent.getId()))
                .thenReturn(List.of(new AgentKnowledgeBase(agent.getId(), UUID.randomUUID())));
    }

    private LlmCompletionResponse textResponse(String text) {
        return new LlmCompletionResponse(text, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    private LlmCompletionResponse toolCallResponse(ToolCall... calls) {
        return new LlmCompletionResponse("", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of(), List.of(calls));
    }

    @Test
    void agentWithNoAttachedKnowledgeBaseGetsNoToolsOfferedAndReturnsTheFirstTextResponse() {
        when(agentKnowledgeBaseRepository.findByAgentId(agent.getId())).thenReturn(List.of());
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList())).thenReturn(textResponse("Hello!"));

        LlmCompletionResponse response = runtime(5, 5).execute(agent, conversation, List.of(), null);

        assertThat(response.text()).isEqualTo("Hello!");
        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(eq(agent.getOrganizationId()), eq(agent.getId()), anyList(), any(), toolsCaptor.capture());
        assertThat(toolsCaptor.getValue()).isEmpty();
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void agentWithAnAttachedKnowledgeBaseIsOfferedEveryRegisteredTool() {
        agentHasAttachedKnowledgeBase();
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList())).thenReturn(textResponse("Hello!"));

        runtime(5, 5).execute(agent, conversation, List.of(), null);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard).executeCompletion(any(), any(), anyList(), any(), toolsCaptor.capture());
        assertThat(toolsCaptor.getValue()).extracting(ToolDefinition::name).containsExactly("search_knowledge_base");
    }

    @Test
    void oneToolCallIsExecutedThenTheLoopContinuesToAFinalAnswer() {
        agentHasAttachedKnowledgeBase();
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"refunds\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Refunds are allowed within 30 days."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{\"results\":[]}"));

        LlmCompletionResponse response = runtime(5, 5).execute(agent, conversation, List.of(), null);

        assertThat(response.text()).isEqualTo("Refunds are allowed within 30 days.");
        verify(toolExecutor, times(1)).execute(eq(call), any());
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), anyList(), any(), anyList());
    }

    @Test
    void theSecondLlmCallIncludesTheAssistantToolCallAndItsResultInTheMessageHistory() {
        agentHasAttachedKnowledgeBase();
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"refunds\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Final answer."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{\"results\":[]}"));

        runtime(5, 5).execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "What is your refund policy?")), null);

        ArgumentCaptor<List<LlmMessage>> messagesCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), messagesCaptor.capture(), any(), anyList());
        List<LlmMessage> secondCallMessages = messagesCaptor.getAllValues().get(1);

        assertThat(secondCallMessages).hasSize(3); // original user message + assistant tool-call turn + tool-result turn
        assertThat(secondCallMessages.get(1).role()).isEqualTo(LlmMessageRole.ASSISTANT);
        assertThat(secondCallMessages.get(1).hasToolCalls()).isTrue();
        assertThat(secondCallMessages.get(2).role()).isEqualTo(LlmMessageRole.TOOL);
        assertThat(secondCallMessages.get(2).toolResult().toolCallId()).isEqualTo("call-1");
    }

    @Test
    void multipleToolCallsInOneResponseAreAllExecutedBeforeTheNextRound() {
        agentHasAttachedKnowledgeBase();
        ToolCall first = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        ToolCall second = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"b\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(first, second))
                .thenReturn(textResponse("Done."));
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("x", "search_knowledge_base", "{}"));

        LlmCompletionResponse response = runtime(5, 5).execute(agent, conversation, List.of(), null);

        assertThat(response.text()).isEqualTo("Done.");
        verify(toolExecutor, times(1)).execute(eq(first), any());
        verify(toolExecutor, times(1)).execute(eq(second), any());
    }

    @Test
    void toolFailureFollowedByAFinalResponseStillReturnsCleanly() {
        agentHasAttachedKnowledgeBase();
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("I couldn't find anything, but here's what I know..."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.failure("call-1", "search_knowledge_base", "Knowledge search failed"));

        LlmCompletionResponse response = runtime(5, 5).execute(agent, conversation, List.of(), null);

        assertThat(response.text()).isEqualTo("I couldn't find anything, but here's what I know...");
    }

    @Test
    void maximumLoopIterationsThrowsWhenTheModelNeverStopsRequestingTools() {
        agentHasAttachedKnowledgeBase();
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"x\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList())).thenReturn(toolCallResponse(call));
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        assertThatThrownBy(() -> runtime(3, 10).execute(agent, conversation, List.of(), null))
                .isInstanceOf(AgentToolLoopLimitExceededException.class);
        verify(llmUsageGuard, times(3)).executeCompletion(any(), any(), anyList(), any(), anyList());
    }

    @Test
    void maximumToolCallsPerRequestStopsExecutingFurtherToolsWithoutInvokingThem() {
        agentHasAttachedKnowledgeBase();
        ToolCall first = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        ToolCall second = new ToolCall("call-2", "search_knowledge_base", "{\"query\":\"b\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(first, second))
                .thenReturn(textResponse("Done despite the limit."));
        when(toolExecutor.execute(eq(first), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        LlmCompletionResponse response = runtime(5, 1).execute(agent, conversation, List.of(), null);

        assertThat(response.text()).isEqualTo("Done despite the limit.");
        verify(toolExecutor, times(1)).execute(eq(first), any());
        verify(toolExecutor, never()).execute(eq(second), any());
    }

    @Test
    void onceTheToolCallBudgetIsExhaustedNoFurtherToolsAreOfferedToTheModel() {
        agentHasAttachedKnowledgeBase();
        ToolCall call = new ToolCall("call-1", "search_knowledge_base", "{\"query\":\"a\"}");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), anyList()))
                .thenReturn(toolCallResponse(call))
                .thenReturn(textResponse("Final."));
        when(toolExecutor.execute(eq(call), any())).thenReturn(ToolResult.success("call-1", "search_knowledge_base", "{}"));

        runtime(5, 1).execute(agent, conversation, List.of(), null);

        ArgumentCaptor<List<ToolDefinition>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(llmUsageGuard, times(2)).executeCompletion(any(), any(), anyList(), any(), toolsCaptor.capture());
        assertThat(toolsCaptor.getAllValues().get(0)).isNotEmpty();
        assertThat(toolsCaptor.getAllValues().get(1)).isEmpty();
    }
}
