package com.aiagent.platform.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderType;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context. Covers {@link ModelRouter}/{@link StreamingModelRouter}'s
 * own job: assembling a {@link ModelRoutingContext} from an {@link Agent} plus plan limits, then
 * delegating to {@link ModelRoutingPolicy} (separately, exhaustively tested in {@code
 * ModelRoutingPolicyTest}). Also proves the plan-restriction integration: an organization's plan
 * is consulted via {@link PlanLimitService}, never hardcoded.
 */
class ModelRouterTest {

    private Agent agent(ModelRoutingMode mode) {
        Agent agent = new Agent();
        agent.setOrganizationId(UUID.randomUUID());
        agent.setName("Test Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agent.setModelRoutingMode(mode);
        return agent;
    }

    private ModelCatalog fullCatalog() {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-opus", "Opus", ModelTier.PREMIUM, true, true, 200000, true)));
        return new ModelCatalog(properties);
    }

    @Test
    void fixedModeAgentIsRoutedToItsOwnConfiguredModelRegardlessOfPlan() {
        PlanLimitService planLimitService = mock(PlanLimitService.class);
        when(planLimitService.allowedModelTiers(any())).thenReturn(java.util.Set.of(ModelTier.FAST));
        ModelRouter router = new ModelRouter(new ModelRoutingPolicy(fullCatalog(), mock(LlmPricingService.class), 300), planLimitService);

        ModelRouteDecision decision = router.route(agent(ModelRoutingMode.FIXED), ConversationChannel.WEB, false, false, false, 20, 0, 0, false);

        assertThat(decision.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(decision.model()).isEqualTo("claude-sonnet-5");
    }

    @Test
    void autoModeConsultsThePlansAllowedTiersRatherThanHardcodingAnyPlanName() {
        PlanLimitService planLimitService = mock(PlanLimitService.class);
        when(planLimitService.allowedModelTiers(any())).thenReturn(EnumSet.of(ModelTier.FAST));
        ModelRouter router = new ModelRouter(new ModelRoutingPolicy(fullCatalog(), mock(LlmPricingService.class), 300), planLimitService);
        Agent agent = agent(ModelRoutingMode.AUTO);

        // A previous-round failure would normally escalate to PREMIUM -- the plan restricts to FAST.
        ModelRouteDecision decision = router.route(agent, ConversationChannel.WEB, false, false, false, 20, 0, 0, true);

        assertThat(decision.tier()).isEqualTo(ModelTier.FAST);
    }

    @Test
    void anOrganizationWithNoBillingRowIsUnrestricted() {
        // PlanLimitService itself already guarantees this (see its Javadoc) -- this test proves
        // ModelRouter correctly passes that unrestricted set through to the policy rather than
        // substituting a hardcoded default.
        PlanLimitService planLimitService = mock(PlanLimitService.class);
        when(planLimitService.allowedModelTiers(any())).thenReturn(EnumSet.allOf(ModelTier.class));
        ModelRouter router = new ModelRouter(new ModelRoutingPolicy(fullCatalog(), mock(LlmPricingService.class), 300), planLimitService);
        Agent agent = agent(ModelRoutingMode.AUTO);

        ModelRouteDecision decision = router.route(agent, ConversationChannel.WEB, false, false, false, 20, 0, 0, true);

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
    }

    @Test
    void streamingRouterAlwaysRequiresStreamingCapability() {
        // Both candidates sit at the SAME (FAST) target tier -- this isolates the streaming
        // capability filter itself. Model routing never escalates tiers to satisfy a capability
        // (see ModelRoutingPolicy.tiersFrom -- it only ever searches the target tier and lower),
        // so a streaming requirement can only be met by a model within the reachable tier range.
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "no-streaming", "NoStream", ModelTier.FAST, true, false, 200000, true),
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "streaming-fast", "Stream", ModelTier.FAST, true, true, 200000, true)));
        ModelCatalog catalog = new ModelCatalog(properties);
        PlanLimitService planLimitService = mock(PlanLimitService.class);
        when(planLimitService.allowedModelTiers(any())).thenReturn(EnumSet.allOf(ModelTier.class));
        StreamingModelRouter router = new StreamingModelRouter(new ModelRoutingPolicy(catalog, mock(LlmPricingService.class), 300), planLimitService);
        Agent agent = agent(ModelRoutingMode.AUTO);

        ModelRouteDecision decision = router.route(agent, false, false, false, 20, 0, 0, false);

        assertThat(decision.model()).isEqualTo("streaming-fast");
    }
}
