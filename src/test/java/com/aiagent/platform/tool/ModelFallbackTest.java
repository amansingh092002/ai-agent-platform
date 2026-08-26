package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderException;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import com.aiagent.platform.router.LlmModelDefinition;
import com.aiagent.platform.router.ModelCatalog;
import com.aiagent.platform.router.ModelCatalogProperties;
import com.aiagent.platform.router.ModelRouteOverride;
import com.aiagent.platform.router.ModelRouter;
import com.aiagent.platform.router.ModelRoutingMode;
import com.aiagent.platform.router.ModelRoutingPolicy;
import com.aiagent.platform.router.ModelTier;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Plain unit test -- no Spring context. Proves {@code AgentRuntime}'s fallback behavior (see its
 * Javadoc's "for a failed LLM round before tool execution, safe fallback may be allowed" rule)
 * AND the phase's own hard "no duplicate side effect" requirement: a tool that already executed
 * in an earlier round is never re-executed just because a LATER round's LLM call fails and falls
 * back to a different model.
 */
class ModelFallbackTest {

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
        when(agentToolRepository.findByAgentIdAndEnabledTrue(any())).thenReturn(List.of());

        agent = new Agent();
        agent.setOrganizationId(UUID.randomUUID());
        agent.setName("Test Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agent.setModelRoutingMode(ModelRoutingMode.AUTO);

        conversation = new Conversation();
        conversation.setOrganizationId(agent.getOrganizationId());
        conversation.setAgentId(agent.getId());
        conversation.setVisitorId("visitor-1");
        conversation.setStatus(ConversationStatus.ACTIVE);
    }

    private ModelCatalog twoFastModelsCatalog() {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.OPENAI, "gpt-5-mini", "Mini", ModelTier.FAST, true, true, 128000, true)));
        return new ModelCatalog(properties);
    }

    private AgentRuntime runtime() {
        ToolRegistry toolRegistry = new ToolRegistry(List.of(fakeTool("check_availability")));
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver resolver = new ToolCallResolver(
                toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository,
                com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);
        com.aiagent.platform.billing.PlanLimitService planLimitService = mock(com.aiagent.platform.billing.PlanLimitService.class);
        when(planLimitService.allowedModelTiers(any())).thenReturn(java.util.EnumSet.allOf(ModelTier.class));
        ModelRouter router = new ModelRouter(
                new ModelRoutingPolicy(twoFastModelsCatalog(), mock(LlmPricingService.class), 300), planLimitService);
        return new AgentRuntime(llmUsageGuard, resolver, router);
    }

    private Tool fakeTool(String name) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{\"available\":true}");
            }
        };
    }

    @Test
    void primaryFailureFallsBackToTheAlternateCandidateAndStillCompletes() {
        ModelRouteOverride primary = new ModelRouteOverride(LlmProviderType.ANTHROPIC, "claude-haiku");
        ModelRouteOverride fallback = new ModelRouteOverride(LlmProviderType.OPENAI, "gpt-5-mini");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(primary)))
                .thenThrow(new LlmProviderException(LlmProviderType.ANTHROPIC, "temporary 5xx"));
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(fallback)))
                .thenReturn(new LlmCompletionResponse("Fell back successfully.", LlmProviderType.OPENAI, "gpt-5-mini", 10, 5, 15, Map.of()));

        AgentRuntimeResult result = runtime().execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "hi")), null, null);

        assertThat(result.isPendingApproval()).isFalse();
        assertThat(result.response().text()).isEqualTo("Fell back successfully.");
        assertThat(result.steps()).hasSize(2);
        assertThat(result.steps().get(0).success()).isFalse();
        assertThat(result.steps().get(1).success()).isTrue();
        assertThat(result.steps().get(1).routeReason()).isEqualTo("FALLBACK_USED");
    }

    @Test
    void whenTheFallbackAlsoFailsTheOriginalExceptionIsRethrownNeverTheFallbacksOwn() {
        ModelRouteOverride primary = new ModelRouteOverride(LlmProviderType.ANTHROPIC, "claude-haiku");
        ModelRouteOverride fallback = new ModelRouteOverride(LlmProviderType.OPENAI, "gpt-5-mini");
        LlmProviderException originalFailure = new LlmProviderException(LlmProviderType.ANTHROPIC, "original failure");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(primary))).thenThrow(originalFailure);
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(fallback)))
                .thenThrow(new LlmProviderException(LlmProviderType.OPENAI, "fallback also failed"));

        assertThatThrownBy(() -> runtime().execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "hi")), null, null))
                .isSameAs(originalFailure);
    }

    @Test
    void aToolThatAlreadyExecutedInAnEarlierRoundIsNeverReExecutedWhenALaterRoundFallsBack() {
        agentToolRepository = mock(AgentToolRepository.class);
        AgentTool agentTool = new AgentTool();
        agentTool.setAgentId(agent.getId());
        agentTool.setToolName("check_availability");
        agentTool.setEnabled(true);
        when(agentToolRepository.findByAgentIdAndEnabledTrue(any())).thenReturn(List.of(agentTool));
        when(agentToolRepository.findByAgentIdAndToolName(any(), eq("check_availability"))).thenReturn(java.util.Optional.of(agentTool));
        when(toolExecutor.execute(any(), any())).thenReturn(ToolResult.success("call_1", "check_availability", "{\"available\":true}"));

        ModelRouteOverride round1Primary = new ModelRouteOverride(LlmProviderType.ANTHROPIC, "claude-haiku");
        // Round 1: tool_use response, from the FIRST-round decision (FAST, first round).
        LlmCompletionResponse toolUseResponse = new LlmCompletionResponse(
                null, LlmProviderType.ANTHROPIC, "claude-haiku", 10, 5, 15, Map.of(),
                List.of(new ToolCall("call_1", "check_availability", "{}")));
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(round1Primary))).thenReturn(toolUseResponse);

        // Round 2 (after a tool already executed -- toolCallsExecutedSoFar=1, iteration=1): this
        // context now escalates to BALANCED/PREMIUM territory in the real policy, but with only
        // two FAST-tier models configured, escalation degrades back down to FAST -- so round 2's
        // primary decision is identical to round 1's. Mocking BOTH the primary (fails) and
        // fallback (succeeds) proves the retry never touches ToolExecutor again.
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(round1Primary)))
                .thenReturn(toolUseResponse)
                .thenThrow(new LlmProviderException(LlmProviderType.ANTHROPIC, "round 2 primary failed"));
        ModelRouteOverride round2Fallback = new ModelRouteOverride(LlmProviderType.OPENAI, "gpt-5-mini");
        when(llmUsageGuard.executeCompletion(any(), any(), anyList(), any(), any(), anyList(), eq(round2Fallback)))
                .thenReturn(new LlmCompletionResponse("Done after fallback.", LlmProviderType.OPENAI, "gpt-5-mini", 10, 5, 15, Map.of()));

        AgentRuntimeResult result = runtime().execute(agent, conversation, List.of(new LlmMessage(LlmMessageRole.USER, "are you open?")), null, null);

        assertThat(result.response().text()).isEqualTo("Done after fallback.");
        // The tool executed exactly once, in round 1 -- the round-2 fallback retry never repeats it.
        verify(toolExecutor, times(1)).execute(any(), any());
    }
}
