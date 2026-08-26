package com.aiagent.platform.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderType;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context. Covers the capability MATRIX as a whole: proves that
 * tool-calling support, streaming support, and context-window size are combined (a model must
 * satisfy ALL of them, not any one), that fallback candidates surfaced alongside the primary pick
 * are themselves capability-compatible (never a "fallback" that would just fail again the same
 * way), that a disabled catalog entry is never selected regardless of fit, and that the router
 * never trades away a required capability for a cheaper tier (see {@link ModelRoutingPolicy}'s own
 * "never select a cheap model that cannot perform the required action" documented rule).
 */
class ModelCapabilityTest {

    private ModelRoutingPolicy policyWith(LlmModelDefinition... definitions) {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(definitions));
        return new ModelRoutingPolicy(new ModelCatalog(properties), mock(LlmPricingService.class), 300);
    }

    private ModelRoutingContext context(
            String configuredModel, boolean toolsOffered, boolean requiresStreaming, int approxPromptTokens) {
        return new ModelRoutingContext(
                LlmProviderType.ANTHROPIC, configuredModel, ModelRoutingMode.AUTO, null, null, EnumSet.allOf(ModelTier.class),
                ConversationChannel.WEB, requiresStreaming, toolsOffered, false, false, approxPromptTokens, 0, 0, false);
    }

    @Test
    void combinedToolCallingAndContextWindowRequirementsMustBothBeSatisfied() {
        // FAST tier has two candidates, each failing a DIFFERENT one of the two requirements --
        // neither is compatible, so the search must degrade past FAST entirely to BALANCED.
        LlmModelDefinition toolCapableButTinyContext =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "tiny-context", "Tiny", ModelTier.FAST, true, true, 100, true);
        LlmModelDefinition bigContextButNoTools =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "no-tools", "NoTools", ModelTier.FAST, false, true, 200000, true);
        LlmModelDefinition balancedFullyCapable =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "balanced-full", "Full", ModelTier.BALANCED, true, true, 200000, true);
        ModelRoutingPolicy policy = policyWith(toolCapableButTinyContext, bigContextButNoTools, balancedFullyCapable);

        ModelRouteDecision decision = policy.decide(context("balanced-full", true, false, 5000));

        assertThat(decision.model()).isEqualTo("balanced-full");
    }

    @Test
    void fallbackCandidatesAreThemselvesCapabilityCompatibleNeverJustAnyLeftoverModel() {
        LlmModelDefinition preferred =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "preferred-fast", "Preferred", ModelTier.FAST, true, true, 200000, true);
        LlmModelDefinition compatibleAlternate =
                new LlmModelDefinition(LlmProviderType.OPENAI, "alternate-fast", "Alternate", ModelTier.FAST, true, true, 200000, true);
        LlmModelDefinition incompatibleNoToolSupport =
                new LlmModelDefinition(LlmProviderType.OPENAI, "no-tools-fast", "NoTools", ModelTier.FAST, false, true, 200000, true);
        ModelRoutingPolicy policy = policyWith(preferred, compatibleAlternate, incompatibleNoToolSupport);

        ModelRouteDecision decision = policy.decide(context("preferred-fast", true, false, 20));

        assertThat(decision.model()).isEqualTo("preferred-fast");
        assertThat(decision.fallbackCandidates()).extracting(ModelRouteDecision.Candidate::model).containsExactly("alternate-fast");
        assertThat(decision.fallbackCandidates()).extracting(ModelRouteDecision.Candidate::model).doesNotContain("no-tools-fast");
    }

    @Test
    void aDisabledCatalogEntryIsNeverSelectedEvenAsTheAgentsOwnPreferredProviderAtTheOnlyFittingTier() {
        LlmModelDefinition disabledOwnProvider =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "disabled-fast", "Disabled", ModelTier.FAST, true, true, 200000, false);
        LlmModelDefinition enabledOtherProvider =
                new LlmModelDefinition(LlmProviderType.OPENAI, "enabled-fast", "Enabled", ModelTier.FAST, true, true, 200000, true);
        ModelRoutingPolicy policy = policyWith(disabledOwnProvider, enabledOtherProvider);

        ModelRouteDecision decision = policy.decide(context("disabled-fast", false, false, 20));

        assertThat(decision.provider()).isEqualTo(LlmProviderType.OPENAI);
        assertThat(decision.model()).isEqualTo("enabled-fast");
    }

    @Test
    void aLongPromptsElevatedComplexityTierNaturallyAlignsWithTheLargerContextWindowItActuallyNeeds() {
        // A >8000-token prompt both (a) elevates complexity straight to PREMIUM and (b) genuinely
        // requires a model whose context window can hold it -- only the PREMIUM model here can.
        LlmModelDefinition fastSmallContext =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "fast-small", "Fast", ModelTier.FAST, true, true, 4000, true);
        LlmModelDefinition premiumBigContext =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "premium-big", "Premium", ModelTier.PREMIUM, true, true, 200000, true);
        ModelRoutingPolicy policy = policyWith(fastSmallContext, premiumBigContext);

        ModelRouteDecision decision = policy.decide(context("premium-big", false, false, 9000));

        assertThat(decision.model()).isEqualTo("premium-big");
        assertThat(decision.tier()).isEqualTo(ModelTier.PREMIUM);
    }

    @Test
    void streamingRequirementExcludesAnOtherwiseIdealNonStreamingCandidate() {
        LlmModelDefinition nonStreaming =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "no-stream", "NoStream", ModelTier.FAST, true, false, 200000, true);
        LlmModelDefinition streaming =
                new LlmModelDefinition(LlmProviderType.ANTHROPIC, "stream", "Stream", ModelTier.FAST, true, true, 200000, true);
        ModelRoutingPolicy policy = policyWith(nonStreaming, streaming);

        ModelRouteDecision decision = policy.decide(context("stream", false, true, 20));

        assertThat(decision.model()).isEqualTo("stream");
    }
}
