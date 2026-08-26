package com.aiagent.platform.agent;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentStatusRequest;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every operation follows the same authorization sequence: resolve the caller's active
 * membership, check the required permission, verify the organization isn't archived (write
 * operations only), then resolve the agent scoped to that organization. All authorization
 * decisions are delegated to {@link OrganizationMembershipService} -- the existing RBAC
 * permission model -- never a second authorization mechanism.
 *
 * <p>{@link #createAgent} additionally checks {@link PlanLimitService#requireAgentCreationAllowed}
 * AFTER authorization passes -- plan limitation is a separate concern from RBAC, never a
 * substitute for it: a user with {@code AGENT_MANAGE} may still be refused by the organization's
 * current plan (see that class's Javadoc).
 */
@Service
public class AgentService {

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final AgentRepository agentRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final PlanLimitService planLimitService;

    public AgentService(
            AgentRepository agentRepository,
            OrganizationMembershipService organizationMembershipService,
            PlanLimitService planLimitService) {
        this.agentRepository = agentRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.planLimitService = planLimitService;
    }

    @Transactional
    public AgentResponse createAgent(UUID organizationId, Long userId, CreateAgentRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        planLimitService.requireAgentCreationAllowed(organizationId);

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName(request.name());
        agent.setDescription(request.description());
        agent.setSystemPrompt(request.systemPrompt());
        agent.setProvider(request.provider());
        agent.setModel(request.model());
        agent.setTemperature(request.temperature());
        agent.setMaxTokens(request.maxTokens());
        agent.setStatus(AgentStatus.ACTIVE);

        return toResponse(agentRepository.save(agent));
    }

    @Transactional(readOnly = true)
    public List<AgentResponse> listAgents(UUID organizationId, Long userId, AgentStatus statusFilter) {
        organizationMembershipService.getActiveMembership(organizationId, userId);

        List<Agent> agents = statusFilter != null
                ? agentRepository.findByOrganizationIdAndStatus(organizationId, statusFilter)
                : agentRepository.findByOrganizationId(organizationId);
        return agents.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AgentResponse getAgent(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return toResponse(requireAgent(organizationId, agentId));
    }

    @Transactional
    public AgentResponse updateAgent(UUID organizationId, UUID agentId, Long userId, UpdateAgentRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        Agent agent = requireAgent(organizationId, agentId);
        agent.setName(request.name());
        agent.setDescription(request.description());
        agent.setSystemPrompt(request.systemPrompt());
        agent.setProvider(request.provider());
        agent.setModel(request.model());
        agent.setTemperature(request.temperature());
        agent.setMaxTokens(request.maxTokens());
        return toResponse(agentRepository.save(agent));
    }

    /** Soft-archives the agent (sets status = ARCHIVED); idempotent if already archived. Never hard-deletes. */
    @Transactional
    public void archiveAgent(UUID organizationId, UUID agentId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        Agent agent = requireAgent(organizationId, agentId);
        if (agent.getStatus() != AgentStatus.ARCHIVED) {
            agent.setStatus(AgentStatus.ARCHIVED);
            agentRepository.save(agent);
        }
    }

    /**
     * ARCHIVED is a terminal state (Production Hardening Phase 6): once archived, no further
     * status transition -- including back to ACTIVE -- is allowed through this endpoint. This
     * matches {@link #archiveAgent}'s own "never un-archives" intent; archiving is meant to be
     * this platform's one-way "this agent is retired" signal, not a toggle.
     */
    @Transactional
    public AgentResponse updateAgentStatus(
            UUID organizationId, UUID agentId, Long userId, UpdateAgentStatusRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        Agent agent = requireAgent(organizationId, agentId);
        if (agent.getStatus() == AgentStatus.ARCHIVED) {
            throw new AgentArchivedException();
        }
        agent.setStatus(request.status());
        return toResponse(agentRepository.save(agent));
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId)
                .orElseThrow(AgentNotFoundException::new);
    }

    private AgentResponse toResponse(Agent agent) {
        return new AgentResponse(
                agent.getId(),
                agent.getOrganizationId(),
                agent.getName(),
                agent.getDescription(),
                agent.getSystemPrompt(),
                agent.getProvider().name(),
                agent.getModel(),
                agent.getTemperature(),
                agent.getMaxTokens(),
                agent.getStatus().name(),
                agent.getCreatedAt(),
                agent.getUpdatedAt(),
                agent.getModelRoutingMode().name(),
                agent.getPreferredModelTier() == null ? null : agent.getPreferredModelTier().name(),
                agent.getMaxModelTier() == null ? null : agent.getMaxModelTier().name());
    }
}
