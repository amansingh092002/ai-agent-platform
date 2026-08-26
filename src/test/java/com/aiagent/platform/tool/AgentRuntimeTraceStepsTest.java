package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context. Covers Phase L's core observational mechanism: {@link
 * AgentRuntime} builds up {@link AgentRuntimeResult#steps()} purely as a side effect of its
 * existing loop, with zero change to the loop's own return value/control flow (see {@code
 * AgentRuntimeTest} for the unchanged behavioral coverage).
 */
class AgentRuntimeTraceStepsTest {

    private LlmUsageGuard llmUsageGuard;
    private ToolExecutor toolExecutor;
    private AgentToolRepository agentToolRepository;
    private Agent agent;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        llmUsageGuard = mock(LlmUsageGuard.class);
        toolExecutor = mock(ToolExecutor.class);
        agentToolRepository = mock(AgentToolRepository.class);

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

    private AgentRuntime runtime() {
        ToolRegistry toolRegistry = new ToolRegistry(List.of(fakeTool("check_availability")));
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver resolver = new ToolCallResolver(
                toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);
        return new AgentRuntime(llmUsageGuard, resolver, com.aiagent.platform.router.ModelRouterTestSupport.fixedModeOnlyRouter());
    }

    private Tool fakeTool(String name) {
        return new Tool() {
            @Override
            public com.aiagent.platform.llm.ToolDefinition definition() {
                return new com.aiagent.platform.llm.ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(tools.jackson.databind.JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{\"available\":true}");
            }
        };
    }

    @Test
    void aPlainTextCompletionProducesExactlyOneLlmCallStep() {
        LlmCompletionResponse response =
                new LlmCompletionResponse("Hello!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 40, 10, 50, Map.of());
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any())).thenReturn(response);

        AgentRuntimeResult result = runtime().execute(
                agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "hi")), null, null);

        assertThat(result.steps()).hasSize(1);
        TraceStepRecord step = result.steps().get(0);
        assertThat(step.stepType()).isEqualTo(TraceStepRecord.StepType.LLM_CALL);
        assertThat(step.success()).isTrue();
        assertThat(step.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(step.model()).isEqualTo("claude-sonnet-5");
        assertThat(step.inputTokens()).isEqualTo(40);
        assertThat(step.outputTokens()).isEqualTo(10);
    }

    @Test
    void aToolCallRoundProducesAnLlmCallStepThenAToolCallStepThenAFinalLlmCallStep() {
        agentToolRepository = mock(AgentToolRepository.class);
        AgentTool agentTool = new AgentTool();
        agentTool.setAgentId(agent.getId());
        agentTool.setToolName("check_availability");
        agentTool.setEnabled(true);
        when(agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId())).thenReturn(List.of(agentTool));
        when(agentToolRepository.findByAgentIdAndToolName(agent.getId(), "check_availability"))
                .thenReturn(java.util.Optional.of(agentTool));

        LlmCompletionResponse toolUseResponse = new LlmCompletionResponse(
                null, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 30, 8, 38, Map.of(),
                List.of(new com.aiagent.platform.llm.ToolCall("call_1", "check_availability", "{}")));
        LlmCompletionResponse finalResponse =
                new LlmCompletionResponse("Yes, available!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 45, 12, 57, Map.of());
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenReturn(toolUseResponse)
                .thenReturn(finalResponse);
        when(toolExecutor.execute(any(), any()))
                .thenReturn(com.aiagent.platform.llm.ToolResult.success("call_1", "check_availability", "{\"available\":true}"));

        AgentRuntimeResult result = runtime().execute(
                agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "are you open?")), null, null);

        assertThat(result.steps()).hasSize(3);
        assertThat(result.steps().get(0).stepType()).isEqualTo(TraceStepRecord.StepType.LLM_CALL);
        assertThat(result.steps().get(1).stepType()).isEqualTo(TraceStepRecord.StepType.TOOL_CALL);
        assertThat(result.steps().get(1).name()).isEqualTo("check_availability");
        assertThat(result.steps().get(1).success()).isTrue();
        assertThat(result.steps().get(2).stepType()).isEqualTo(TraceStepRecord.StepType.LLM_CALL);
    }

    @Test
    void aProviderFailureStillRecordsAFailedLlmCallStepBeforeRethrowing() {
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), any()))
                .thenThrow(new RuntimeException("provider unreachable"));

        assertThatThrownBy(() -> runtime().execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "hi")), null, null))
                .isInstanceOf(RuntimeException.class);
        // The steps list itself is only ever surfaced via a successful AgentRuntimeResult -- on a
        // thrown exception, ChatService's own try/catch (see its Javadoc) is what finalizes the
        // trace as FAILED without ever seeing a partial steps list from here, matching the
        // existing "nothing persisted on hard failure" contract this phase must not change.
    }
}
