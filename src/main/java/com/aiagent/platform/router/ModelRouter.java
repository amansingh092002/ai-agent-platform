package com.aiagent.platform.router;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import org.springframework.stereotype.Component;

/**
 * The non-streaming entry point {@code AgentRuntime} consults once per LLM round-trip -- see the
 * phase's own target architecture ({@code AgentRuntime -> ModelRouter -> selected provider/model
 * -> existing LlmUsageGuard -> LLM}). Builds a {@link ModelRoutingContext} from the agent's own
 * configuration plus plain structural facts about the current round, then delegates the actual
 * decision to {@link ModelRoutingPolicy} -- this class owns none of the routing logic itself,
 * only context assembly, so {@link ModelRoutingPolicy} stays the single shared decision-maker
 * for both this and {@code StreamingModelRouter}.
 *
 * <p><strong>Hard safety boundary (never violated):</strong> this class does not, and cannot,
 * bypass {@code LlmUsageGuard}/{@code OrganizationLlmQuota}/{@code PlanLimitService}/{@code
 * GuardrailEngine}/{@code ToolPolicyEngine}/{@code ApprovalService}/tenant authorization/rate
 * limits -- it only ever chooses a CANDIDATE provider/model; every one of those systems still
 * runs, completely unmodified, on whatever the router selects (see {@code
 * LlmUsageGuard#executeCompletion}'s additive override overload).
 */
@Component
public class ModelRouter {

    private final ModelRoutingPolicy routingPolicy;
    private final PlanLimitService planLimitService;

    public ModelRouter(ModelRoutingPolicy routingPolicy, PlanLimitService planLimitService) {
        this.routingPolicy = routingPolicy;
        this.planLimitService = planLimitService;
    }

    public ModelRouteDecision route(
            Agent agent, ConversationChannel channel, boolean toolsOffered, boolean hasRagContext, boolean hasMemoryContext,
            int approxPromptTokens, int iteration, int toolCallsExecutedSoFar, boolean previousRoundFailed) {
        ModelRoutingContext context = new ModelRoutingContext(
                agent.getProvider(), agent.getModel(), agent.getModelRoutingMode(), agent.getPreferredModelTier(), agent.getMaxModelTier(),
                planLimitService.allowedModelTiers(agent.getOrganizationId()), channel, false, toolsOffered, hasRagContext, hasMemoryContext,
                approxPromptTokens, iteration, toolCallsExecutedSoFar, previousRoundFailed);
        return routingPolicy.decide(context);
    }
}
