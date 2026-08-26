package com.aiagent.platform.router;

import com.aiagent.platform.llm.LlmProviderType;

/**
 * Carries a {@link ModelRouter}/{@link ModelRoutingPolicy} decision into {@code
 * LlmUsageGuard#executeCompletion}'s additive override overload -- the ONLY way a routed
 * provider/model ever reaches the actual completion call. {@code LlmUsageGuard} itself has zero
 * knowledge of routing logic; it only accepts "use this provider/model instead of the agent's own
 * configured one for this one call" and still runs the EXACT SAME quota check/reservation/
 * finalization it always has (see its Javadoc's hard safety boundary).
 */
public record ModelRouteOverride(LlmProviderType provider, String model) {

    public static ModelRouteOverride from(ModelRouteDecision decision) {
        return new ModelRouteOverride(decision.provider(), decision.model());
    }
}
