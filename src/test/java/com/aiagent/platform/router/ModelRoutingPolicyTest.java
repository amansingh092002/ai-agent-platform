package com.aiagent.platform.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderType;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context, no network call (see the phase's own "no network request
 * for routing" performance requirement -- every assertion here runs in-process against an
 * in-memory catalog). Covers FIXED-mode passthrough, deterministic complexity-tier computation,
 * preferred/max-tier clamping, plan restriction, capability-aware model selection, tier
 * degradation, and cost estimation (known and unknown pricing).
 */
class ModelRoutingPolicyTest {

    private ModelCatalog fullCatalog() {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-haiku", "Haiku", ModelTier.FAST, true, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-sonnet-5", "Sonnet", ModelTier.BALANCED, true, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "claude-opus", "Opus", ModelTier.PREMIUM, true, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.OPENAI, "gpt-5-mini", "Mini", ModelTier.FAST, true, true, 128000, true),
                new LlmModelDefinition(LlmProviderType.OPENAI, "gpt-5", "GPT-5", ModelTier.BALANCED, true, true, 128000, true)));
        return new ModelCatalog(properties);
    }

    private ModelRoutingPolicy policy(ModelCatalog catalog, LlmPricingService pricingService) {
        return new ModelRoutingPolicy(catalog, pricingService, 300);
    }

    private ModelRoutingContext autoContext(
            ModelTier preferredTier, ModelTier maxTier, Set<ModelTier> planAllowedTiers, boolean toolsOffered, boolean hasRag, boolean hasMemory,
            int approxTokens, int iteration, int toolCallsExecutedSoFar, boolean previousRoundFailed) {
        return new ModelRoutingContext(
                LlmProviderType.ANTHROPIC, "claude-sonnet-5", ModelRoutingMode.AUTO, preferredTier, maxTier, planAllowedTiers,
                ConversationChannel.WEB, false, toolsOffered, hasRag, hasMemory, approxTokens, iteration, toolCallsExecutedSoFar, previousRoundFailed);
    }

    @Test
    void fixedModeAlwaysReturnsTheAgentsOwnConfiguredProviderAndModelUnchanged() {
        ModelRoutingContext context = new ModelRoutingContext(
                LlmProviderType.OPENAI, "some-custom-fine-tuned-model", ModelRoutingMode.FIXED, null, null, EnumSet.allOf(ModelTier.class),
                ConversationChannel.WEB, false, true, true, true, 50000, 5, 5, true);

        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class)).decide(context);

        assertThat(decision.provider()).isEqualTo(LlmProviderType.OPENAI);
        assertThat(decision.model()).isEqualTo("some-custom-fine-tuned-model");
        assertThat(decision.reasonCode()).isEqualTo("FIXED_MODE");
        assertThat(decision.fallbackUsed()).isFalse();
    }

    @Test
    void aShortFirstRoundWithNoToolsOrContextRoutesToFast() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.FAST);
        assertThat(decision.reasonCode()).isEqualTo("LOW_COMPLEXITY");
    }

    @Test
    void toolsOfferedRoutesToAtLeastBalanced() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), true, false, false, 20, 0, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.BALANCED);
    }

    @Test
    void ragContextRoutesToAtLeastBalanced() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, true, false, 20, 0, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.BALANCED);
    }

    @Test
    void aPreviousRoundFailureEscalatesToPremium() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, true));

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
        assertThat(decision.reasonCode()).isEqualTo("HIGH_COMPLEXITY");
    }

    @Test
    void multiRoundReasoningEscalatesToPremium() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 2, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
    }

    @Test
    void twoOrMoreExecutedToolCallsEscalatesToPremium() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), true, false, false, 20, 1, 2, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
    }

    @Test
    void aVeryLongPromptEscalatesToPremiumEvenOnTheFirstRound() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 50000, 0, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
    }

    @Test
    void aPreferredTierActsAsAFloorEvenForAnOtherwiseLowComplexityRequest() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(ModelTier.PREMIUM, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
        assertThat(decision.reasonCode()).isEqualTo("RAISED_BY_PREFERRED_TIER");
    }

    @Test
    void anAgentMaxTierClampsEvenHighComplexitySignals() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, ModelTier.FAST, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, true));

        assertThat(decision.tier()).isEqualTo(ModelTier.FAST);
        assertThat(decision.reasonCode()).isEqualTo("CLAMPED_BY_PLAN_OR_AGENT_LIMIT");
    }

    @Test
    void aPlanThatOnlyAllowsFastClampsEvenAHighComplexitySignal() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.of(ModelTier.FAST), false, false, false, 20, 0, 0, true));

        assertThat(decision.tier()).isEqualTo(ModelTier.FAST);
    }

    @Test
    void aCandidateFromTheAgentsOwnProviderIsPreferredOverAnEquallyCompatibleOtherProvider() {
        ModelRouteDecision decision = policy(fullCatalog(), mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(decision.model()).isEqualTo("claude-haiku");
    }

    @Test
    void toolCallingRequirementExcludesAnIncompatibleModelEvenAtTheTargetTier() {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "no-tools-fast", "NoTools", ModelTier.FAST, false, true, 200000, true),
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "tools-balanced", "Tools", ModelTier.BALANCED, true, true, 200000, true)));
        ModelCatalog catalog = new ModelCatalog(properties);

        ModelRouteDecision decision = policy(catalog, mock(LlmPricingService.class))
                .decide(autoContext(ModelTier.FAST, null, EnumSet.allOf(ModelTier.class), true, false, false, 20, 0, 0, false));

        // FAST has no tool-calling-capable model -- must NOT silently pick the incompatible FAST
        // model just because it's cheaper (see the phase's own "never select a cheap model that
        // cannot perform the required action" requirement).
        assertThat(decision.model()).isEqualTo("tools-balanced");
    }

    @Test
    void whenNoCompatibleModelExistsAnywhereItFallsBackToTheAgentsOwnConfiguredModel() {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of());
        ModelCatalog emptyCatalog = new ModelCatalog(properties);

        ModelRouteDecision decision = policy(emptyCatalog, mock(LlmPricingService.class))
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(decision.model()).isEqualTo("claude-sonnet-5");
        assertThat(decision.reasonCode()).isEqualTo("NO_COMPATIBLE_MODEL_IN_CATALOG");
    }

    @Test
    void costEstimationReusesLlmPricingServiceAndMarksItEstimatedWhenKnown() {
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(eq(LlmProviderType.ANTHROPIC), any(), anyInt(), anyInt())).thenReturn(Optional.of(BigDecimal.valueOf(0.0123)));

        ModelRouteDecision decision = policy(fullCatalog(), pricingService)
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.costEstimated()).isTrue();
        assertThat(decision.estimatedCostUsd()).isEqualByComparingTo(BigDecimal.valueOf(0.0123));
    }

    @Test
    void costEstimationNeverFabricatesANumberWhenPricingIsUnknown() {
        LlmPricingService pricingService = mock(LlmPricingService.class);
        when(pricingService.estimateCostUsd(any(), any(), anyInt(), anyInt())).thenReturn(Optional.empty());

        ModelRouteDecision decision = policy(fullCatalog(), pricingService)
                .decide(autoContext(null, null, EnumSet.allOf(ModelTier.class), false, false, false, 20, 0, 0, false));

        assertThat(decision.costEstimated()).isFalse();
        assertThat(decision.estimatedCostUsd()).isNull();
    }

    @Test
    void routingIsDeterministicForIdenticalInput() {
        ModelRoutingPolicy policy = policy(fullCatalog(), mock(LlmPricingService.class));
        ModelRoutingContext context = autoContext(null, null, EnumSet.allOf(ModelTier.class), true, true, false, 500, 1, 1, false);

        ModelRouteDecision first = policy.decide(context);
        ModelRouteDecision second = policy.decide(context);

        assertThat(first).isEqualTo(second);
    }
}
