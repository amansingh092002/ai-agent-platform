package com.aiagent.platform.router;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import org.springframework.stereotype.Component;

/**
 * The streaming-voice counterpart of {@link ModelRouter} -- see the phase's own target
 * architecture ({@code RealtimeAgentTurn -> StreamingModelRouter -> selected StreamingLlmProvider
 * -> existing streaming quota accounting -> LLM}). Shares the exact same {@link
 * ModelRoutingPolicy} decision logic; the only difference is {@code requiresStreaming} is always
 * {@code true} here (see {@link ModelRoutingContext#requiresStreaming()}) -- a candidate that
 * cannot stream is never selected for a live voice turn, regardless of tier.
 *
 * <p>Never changes {@code VOICE_REALTIME_ENABLED}/{@code
 * VOICE_REALTIME_LLM_STREAMING_ENABLED}'s existing fallback behavior -- those flags are checked
 * BEFORE this class is ever consulted (see {@code RealtimeVoiceOrchestrator}); this class only
 * chooses WHICH streaming-capable candidate to use once streaming is already known to be active.
 */
@Component
public class StreamingModelRouter {

    private final ModelRoutingPolicy routingPolicy;
    private final PlanLimitService planLimitService;

    public StreamingModelRouter(ModelRoutingPolicy routingPolicy, PlanLimitService planLimitService) {
        this.routingPolicy = routingPolicy;
        this.planLimitService = planLimitService;
    }

    public ModelRouteDecision route(
            Agent agent, boolean toolsOffered, boolean hasRagContext, boolean hasMemoryContext, int approxPromptTokens, int iteration,
            int toolCallsExecutedSoFar, boolean previousRoundFailed) {
        ModelRoutingContext context = new ModelRoutingContext(
                agent.getProvider(), agent.getModel(), agent.getModelRoutingMode(), agent.getPreferredModelTier(), agent.getMaxModelTier(),
                planLimitService.allowedModelTiers(agent.getOrganizationId()), ConversationChannel.VOICE, true, toolsOffered, hasRagContext,
                hasMemoryContext, approxPromptTokens, iteration, toolCallsExecutedSoFar, previousRoundFailed);
        return routingPolicy.decide(context);
    }
}
