package com.aiagent.platform.router;

import com.aiagent.platform.llm.LlmPricingService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The deterministic core of model selection -- used by both {@link ModelRouter} (non-streaming)
 * and {@code StreamingModelRouter} (voice), so tier/complexity logic is never duplicated between
 * the two entry points the phase's own target architecture calls for.
 *
 * <p><strong>{@link ModelRoutingMode#FIXED} is an unconditional passthrough</strong> -- the
 * agent's own configured provider/model is always returned unchanged; every signal below is
 * computed ONLY for {@link ModelRoutingMode#AUTO} agents. This is what guarantees zero behavior
 * change for every agent created before this phase (which all default to {@code FIXED} -- see
 * the V27 migration).
 *
 * <p><strong>Complexity signals (V1, deliberately deterministic -- see the phase's own "do not
 * immediately add an LLM classifier" requirement):</strong>
 * <ul>
 *   <li>{@code PREMIUM}: a previous round in this same turn already failed, this is the third or
 *       later LLM round-trip of the turn (multi-round reasoning/recovery), two or more tool calls
 *       have already executed this turn, or the prompt is unusually long.
 *   <li>{@code BALANCED}: tools are offered, RAG or memory context is present, or this is a
 *       follow-up round after at least one earlier round in the same turn.
 *   <li>{@code FAST}: none of the above -- a short, first-round, tool-free, context-free request.
 * </ul>
 * A configured {@code preferredTier} acts as a FLOOR (never downgrades below it); complexity can
 * still escalate above it. A configured {@code maxTier} and the organization's plan-allowed
 * tiers act as a CEILING that always wins over both preference and complexity -- see {@link
 * #clampTier}.
 *
 * <p><strong>Model selection</strong> prefers a compatible model from the agent's OWN configured
 * provider family first (see {@link ModelCatalog#findCompatiblePreferringProvider}), minimizing
 * provider fallback; only crosses providers when no compatible option exists in the preferred
 * one. A candidate MUST support tool calling if tools are offered, MUST support streaming if the
 * caller requires it (voice), and MUST have a context window large enough for the current
 * prompt -- never trading away tool/RAG correctness for cost (see the phase's own "never select a
 * cheap model that cannot perform the required action" requirement). If no compatible model
 * exists at the target tier, tiers are searched downward (never upward, since a lower tier is by
 * definition a subset of "cheaper," never a capability upgrade) before finally degrading all the
 * way back to the agent's own originally configured model as an absolute last resort.
 */
@Component
public class ModelRoutingPolicy {

    private static final int LONG_CONTEXT_THRESHOLD_TOKENS = 8000;

    private final ModelCatalog catalog;
    private final LlmPricingService pricingService;
    private final int assumedOutputTokensForEstimation;

    public ModelRoutingPolicy(
            ModelCatalog catalog, LlmPricingService pricingService,
            @Value("${app.llm.models.assumed-output-tokens-for-estimation:300}") int assumedOutputTokensForEstimation) {
        this.catalog = catalog;
        this.pricingService = pricingService;
        this.assumedOutputTokensForEstimation = assumedOutputTokensForEstimation;
    }

    public ModelRouteDecision decide(ModelRoutingContext context) {
        if (context.mode() == ModelRoutingMode.FIXED) {
            ModelTier reportedTier = catalog.find(context.configuredProvider(), context.configuredModel())
                    .map(LlmModelDefinition::tier)
                    .orElse(ModelTier.BALANCED);
            return withEstimatedCost(ModelRouteDecision.fixed(context.configuredProvider(), context.configuredModel(), reportedTier), context);
        }

        ModelTier complexityTier = computeComplexityTier(context);
        ModelTier targetTier = clampTier(complexityTier, context);

        for (ModelTier tier : tiersFrom(targetTier)) {
            List<LlmModelDefinition> compatible = catalog.findCompatiblePreferringProvider(
                    tier, context.toolsOffered(), context.requiresStreaming(), context.approxPromptTokens(), context.configuredProvider());
            if (!compatible.isEmpty()) {
                LlmModelDefinition selected = compatible.get(0);
                List<ModelRouteDecision.Candidate> fallbacks = compatible.stream()
                        .skip(1)
                        .limit(2)
                        .map(d -> new ModelRouteDecision.Candidate(d.provider(), d.modelId()))
                        .toList();
                String reasonCode = reasonCode(complexityTier, targetTier, tier);
                ModelRouteDecision decision =
                        new ModelRouteDecision(selected.provider(), selected.modelId(), tier, reasonCode, null, false, false, fallbacks);
                return withEstimatedCost(decision, context);
            }
        }

        // Absolute last resort -- no compatible model anywhere in the catalog at or below the
        // target tier. Never leaves a turn without a usable decision: fall back to the agent's
        // own already-configured, presumably-working provider/model.
        ModelRouteDecision fallback = new ModelRouteDecision(
                context.configuredProvider(), context.configuredModel(), complexityTier, "NO_COMPATIBLE_MODEL_IN_CATALOG", null, false, true, List.of());
        return withEstimatedCost(fallback, context);
    }

    private ModelTier computeComplexityTier(ModelRoutingContext context) {
        boolean high = context.previousRoundFailed()
                || context.iteration() >= 2
                || context.toolCallsExecutedSoFar() >= 2
                || context.approxPromptTokens() > LONG_CONTEXT_THRESHOLD_TOKENS;
        if (high) {
            return ModelTier.PREMIUM;
        }
        boolean medium = context.toolsOffered() || context.hasRagContext() || context.hasMemoryContext() || context.iteration() >= 1;
        return medium ? ModelTier.BALANCED : ModelTier.FAST;
    }

    private ModelTier clampTier(ModelTier complexityTier, ModelRoutingContext context) {
        ModelTier floor = context.preferredTier() != null ? context.preferredTier() : ModelTier.FAST;
        ModelTier withFloor = max(complexityTier, floor);

        ModelTier agentCeiling = context.maxTier() != null ? context.maxTier() : ModelTier.PREMIUM;
        ModelTier planCeiling = highestAllowed(context.planAllowedTiers());
        ModelTier ceiling = min(agentCeiling, planCeiling);

        return min(withFloor, ceiling);
    }

    private String reasonCode(ModelTier complexityTier, ModelTier targetTier, ModelTier actualTier) {
        if (actualTier != targetTier) {
            return "DEGRADED_NO_COMPATIBLE_MODEL_AT_" + targetTier;
        }
        if (targetTier != complexityTier) {
            return complexityTier.ordinal() > targetTier.ordinal() ? "CLAMPED_BY_PLAN_OR_AGENT_LIMIT" : "RAISED_BY_PREFERRED_TIER";
        }
        return switch (complexityTier) {
            case PREMIUM -> "HIGH_COMPLEXITY";
            case BALANCED -> "MODERATE_COMPLEXITY";
            case FAST -> "LOW_COMPLEXITY";
        };
    }

    private ModelTier highestAllowed(Set<ModelTier> planAllowedTiers) {
        if (planAllowedTiers == null || planAllowedTiers.isEmpty()) {
            return ModelTier.PREMIUM;
        }
        return planAllowedTiers.stream().max(java.util.Comparator.naturalOrder()).orElse(ModelTier.PREMIUM);
    }

    private List<ModelTier> tiersFrom(ModelTier startingAt) {
        return switch (startingAt) {
            case PREMIUM -> List.of(ModelTier.PREMIUM, ModelTier.BALANCED, ModelTier.FAST);
            case BALANCED -> List.of(ModelTier.BALANCED, ModelTier.FAST);
            case FAST -> List.of(ModelTier.FAST);
        };
    }

    private ModelTier max(ModelTier a, ModelTier b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    private ModelTier min(ModelTier a, ModelTier b) {
        return a.ordinal() <= b.ordinal() ? a : b;
    }

    /** Reuses the EXISTING {@link LlmPricingService} exclusively -- never a second, duplicated pricing system (see the phase's own explicit requirement). Uses the current prompt size as the input-token estimate and a configurable assumed output length -- both clearly marked {@code costEstimated=true} only when pricing data is actually known; {@code null}/{@code false} otherwise, never a fabricated number. */
    private ModelRouteDecision withEstimatedCost(ModelRouteDecision decision, ModelRoutingContext context) {
        java.util.Optional<BigDecimal> cost = pricingService.estimateCostUsd(
                decision.provider(), decision.model(), context.approxPromptTokens(), assumedOutputTokensForEstimation);
        return new ModelRouteDecision(
                decision.provider(), decision.model(), decision.tier(), decision.reasonCode(), cost.orElse(null), cost.isPresent(),
                decision.fallbackUsed(), decision.fallbackCandidates());
    }
}
