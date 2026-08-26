package com.aiagent.platform.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderType;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context. Proves cost estimation exclusively reuses the EXISTING
 * {@link LlmPricingService} (never a second, invented pricing table -- see the phase's own
 * explicit requirement), never fabricates a number when pricing is unknown, and always prices the
 * model that was ACTUALLY selected (post tier-degradation/fallback), not the originally requested
 * one.
 */
class ModelCostEstimationTest {

    private ModelCatalog catalogWith(LlmModelDefinition... definitions) {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(definitions));
        return new ModelCatalog(properties);
    }

    private ModelRoutingContext autoContext(String configuredModel, int approxPromptTokens) {
        return new ModelRoutingContext(
                LlmProviderType.ANTHROPIC, configuredModel, ModelRoutingMode.AUTO, null, null, EnumSet.allOf(ModelTier.class),
                ConversationChannel.WEB, false, false, false, false, approxPromptTokens, 0, 0, false);
    }

    private ModelRoutingContext fixedContext(String configuredModel, int approxPromptTokens) {
        return new ModelRoutingContext(
                LlmProviderType.ANTHROPIC, configuredModel, ModelRoutingMode.FIXED, null, null, EnumSet.allOf(ModelTier.class),
                ConversationChannel.WEB, false, false, false, false, approxPromptTokens, 0, 0, false);
    }

    @Test
    void knownPricingIsSurfacedExactlyAsTheServiceReportsItWithCostEstimatedTrue() {
        ModelCatalog catalog = catalogWith(new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true));
        LlmPricingService pricingService = mock(LlmPricingService.class);
        BigDecimal exactCost = new BigDecimal("0.001234");
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), eq("claude-haiku"), eq(50), eq(300))).thenReturn(Optional.of(exactCost));
        ModelRoutingPolicy policy = new ModelRoutingPolicy(catalog, pricingService, 300);

        ModelRouteDecision decision = policy.decide(autoContext("claude-haiku", 50));

        assertThat(decision.costEstimated()).isTrue();
        assertThat(decision.estimatedCostUsd()).isEqualByComparingTo(exactCost);
    }

    @Test
    void unknownPricingNeverFabricatesANumber() {
        ModelCatalog catalog = catalogWith(new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true));
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), eq("claude-haiku"), eq(50), eq(300))).thenReturn(Optional.empty());
        ModelRoutingPolicy policy = new ModelRoutingPolicy(catalog, pricingService, 300);

        ModelRouteDecision decision = policy.decide(autoContext("claude-haiku", 50));

        assertThat(decision.costEstimated()).isFalse();
        assertThat(decision.estimatedCostUsd()).isNull();
    }

    @Test
    void theConfiguredAssumedOutputTokenCountIsUsedForEveryEstimate() {
        ModelCatalog catalog = catalogWith(new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true));
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), eq("claude-haiku"), eq(50), eq(777))).thenReturn(Optional.of(BigDecimal.TEN));
        ModelRoutingPolicy policy = new ModelRoutingPolicy(catalog, pricingService, 777);

        ModelRouteDecision decision = policy.decide(autoContext("claude-haiku", 50));

        verify(pricingService).estimateCostUsd(LlmProviderType.ANTHROPIC, "claude-haiku", 50, 777);
        assertThat(decision.costEstimated()).isTrue();
    }

    @Test
    void costIsEstimatedForTheModelActuallySelectedAfterTierDegradationNotTheOriginallyTargetedOne() {
        // Complexity signals point at BALANCED (tools offered), but no BALANCED model exists --
        // the search degrades to FAST. Pricing must be queried for the FAST model that was truly
        // picked, never for a hypothetical BALANCED model that was never actually selected.
        ModelCatalog catalog = catalogWith(new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true));
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), eq("claude-haiku"), eq(20), eq(300))).thenReturn(Optional.of(new BigDecimal("0.01")));
        ModelRoutingPolicy policy = new ModelRoutingPolicy(catalog, pricingService, 300);
        ModelRoutingContext toolsOfferedContext = new ModelRoutingContext(
                LlmProviderType.ANTHROPIC, "claude-haiku", ModelRoutingMode.AUTO, null, null, EnumSet.allOf(ModelTier.class),
                ConversationChannel.WEB, false, true, false, false, 20, 0, 0, false);

        ModelRouteDecision decision = policy.decide(toolsOfferedContext);

        assertThat(decision.tier()).isEqualTo(ModelTier.FAST);
        assertThat(decision.model()).isEqualTo("claude-haiku");
        assertThat(decision.costEstimated()).isTrue();
        verify(pricingService).estimateCostUsd(LlmProviderType.ANTHROPIC, "claude-haiku", 20, 300);
    }

    @Test
    void fixedModeAgentsAlsoReceiveACostEstimateWhenPricingIsKnown() {
        ModelCatalog catalog = catalogWith(new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-sonnet-5", "Sonnet", ModelTier.BALANCED, true, true, 200000, true));
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), eq("claude-sonnet-5"), eq(100), eq(300))).thenReturn(Optional.of(new BigDecimal("0.02")));
        ModelRoutingPolicy policy = new ModelRoutingPolicy(catalog, pricingService, 300);

        ModelRouteDecision decision = policy.decide(fixedContext("claude-sonnet-5", 100));

        assertThat(decision.reasonCode()).isEqualTo("FIXED_MODE");
        assertThat(decision.costEstimated()).isTrue();
        assertThat(decision.estimatedCostUsd()).isEqualByComparingTo("0.02");
    }
}
