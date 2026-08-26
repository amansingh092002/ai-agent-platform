package com.aiagent.platform.router;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Organization-scoped, permission-checked facade over one agent's {@link ModelRoutingMode}/
 * {@link ModelTier} configuration, plus the side-effect-free route-explanation endpoint (see the
 * phase's own "no LLM call should happen for route explanation" requirement). Reuses the
 * EXISTING {@code AGENT_VIEW}/{@code AGENT_MANAGE} permissions -- routing mode is agent
 * configuration, not a meaningfully different authority (see the phase's own "avoid
 * configuration explosion" guidance), so this deliberately does NOT introduce a new permission.
 */
@Service
public class AgentModelRoutingService {

    private static final String PERMISSION_AGENT_VIEW = "AGENT_VIEW";
    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final AgentRepository agentRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final ModelRouter modelRouter;
    private final TransactionTemplate transactionTemplate;

    public AgentModelRoutingService(
            AgentRepository agentRepository, OrganizationMembershipService organizationMembershipService, ModelRouter modelRouter,
            PlatformTransactionManager transactionManager) {
        this.agentRepository = agentRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.modelRouter = modelRouter;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Agent getConfig(UUID organizationId, UUID agentId, Long userId) {
        requireView(organizationId, userId);
        return requireAgent(organizationId, agentId);
    }

    public Agent updateConfig(UUID organizationId, UUID agentId, Long userId, ModelRoutingMode mode, ModelTier preferredTier, ModelTier maxTier) {
        requireManage(organizationId, userId);
        return transactionTemplate.execute(status -> {
            Agent agent = requireAgent(organizationId, agentId);
            agent.setModelRoutingMode(mode);
            agent.setPreferredModelTier(preferredTier);
            agent.setMaxModelTier(maxTier);
            return agentRepository.save(agent);
        });
    }

    /**
     * The section 21 "routing simulation" endpoint -- computes and returns EXACTLY what {@code
     * ModelRouter} would decide for a hypothetical first round of a turn with the given
     * characteristics, WITHOUT ever calling an LLM (see {@link ModelRouter}'s Javadoc; {@link
     * ModelRoutingPolicy#decide} is pure computation, no network call). Useful for debugging and
     * customer transparency -- never itself a source of authorization or billing truth.
     */
    public ModelRouteDecision explainRoute(
            UUID organizationId, UUID agentId, Long userId, boolean toolsOffered, boolean hasRagContext, boolean hasMemoryContext,
            int approxPromptTokens) {
        requireView(organizationId, userId);
        Agent agent = requireAgent(organizationId, agentId);
        return modelRouter.route(agent, ConversationChannel.WEB, toolsOffered, hasRagContext, hasMemoryContext, approxPromptTokens, 0, 0, false);
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
    }

    private void requireView(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_VIEW);
    }

    private void requireManage(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
    }
}
