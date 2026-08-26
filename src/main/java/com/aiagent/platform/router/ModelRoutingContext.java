package com.aiagent.platform.router;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmProviderType;
import java.util.Set;

/**
 * Everything one {@link ModelRoutingPolicy} decision needs -- built exclusively from values the
 * caller already trusts ({@code Agent}'s own configuration, plan limits already resolved by
 * {@code PlanLimitService}, and plain structural facts about the current round). Never carries
 * anything from the LLM's own output or the user's raw text beyond its approximate length --
 * {@code ModelRouter} does not classify intent semantically in V1 (see the phase's own "do not
 * immediately add an LLM classifier" requirement).
 */
public record ModelRoutingContext(
        LlmProviderType configuredProvider,
        String configuredModel,
        ModelRoutingMode mode,
        ModelTier preferredTier,
        ModelTier maxTier,
        Set<ModelTier> planAllowedTiers,
        ConversationChannel channel,
        boolean requiresStreaming,
        boolean toolsOffered,
        boolean hasRagContext,
        boolean hasMemoryContext,
        int approxPromptTokens,
        int iteration,
        int toolCallsExecutedSoFar,
        boolean previousRoundFailed) {
}
