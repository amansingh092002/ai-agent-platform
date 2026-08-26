package com.aiagent.platform.router;

import com.aiagent.platform.llm.LlmProviderType;
import java.math.BigDecimal;
import java.util.List;

/**
 * The result of one {@link ModelRoutingPolicy}/{@link ModelRouter} decision. {@code
 * fallbackCandidates} is an ordered list of alternative {@code (provider, model)} pairs a caller
 * MAY retry with if the primary candidate's LLM call itself fails -- never a list of models to
 * blindly cascade through for anything beyond that one retry (see {@code AgentRuntime}'s Javadoc
 * on why this is safe).
 */
public record ModelRouteDecision(
        LlmProviderType provider,
        String model,
        ModelTier tier,
        String reasonCode,
        BigDecimal estimatedCostUsd,
        boolean costEstimated,
        boolean fallbackUsed,
        List<Candidate> fallbackCandidates) {

    public record Candidate(LlmProviderType provider, String model) {
    }

    public static ModelRouteDecision fixed(LlmProviderType provider, String model, ModelTier tier) {
        return new ModelRouteDecision(provider, model, tier, "FIXED_MODE", null, false, false, List.of());
    }
}
