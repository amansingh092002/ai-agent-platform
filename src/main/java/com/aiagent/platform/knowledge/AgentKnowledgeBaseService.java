package com.aiagent.platform.knowledge;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages which {@link KnowledgeBase}s an {@link Agent} uses (see {@link AgentKnowledgeBase}).
 * Both sides of the association are always independently verified to belong to the SAME
 * organization before being linked -- {@link #replace} resolves the agent scoped to {@code
 * organizationId} exactly like {@code AgentService}, and resolves every requested knowledge base
 * id scoped to that same {@code organizationId} exactly like {@code KnowledgeBaseService} -- an
 * agent from one organization can never be attached to another organization's knowledge base,
 * even if the caller already knows that knowledge base's id.
 */
@Service
public class AgentKnowledgeBaseService {

    private static final String PERMISSION_KNOWLEDGE_MANAGE = "KNOWLEDGE_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final AgentKnowledgeBaseRepository agentKnowledgeBaseRepository;

    public AgentKnowledgeBaseService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            KnowledgeBaseRepository knowledgeBaseRepository,
            AgentKnowledgeBaseRepository agentKnowledgeBaseRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.agentKnowledgeBaseRepository = agentKnowledgeBaseRepository;
    }

    @Transactional(readOnly = true)
    public List<KnowledgeBaseResponse> list(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireAgent(organizationId, agentId);

        List<UUID> knowledgeBaseIds =
                agentKnowledgeBaseRepository.findByAgentId(agentId).stream().map(AgentKnowledgeBase::getKnowledgeBaseId).toList();
        // Re-scoped by organizationId here too (not just trusting the join rows) -- cheap
        // defense in depth consistent with this codebase's "never trust a single check" bias.
        return knowledgeBaseIds.stream()
                .map(id -> knowledgeBaseRepository.findByIdAndOrganizationId(id, organizationId))
                .flatMap(java.util.Optional::stream)
                .map(this::toResponse)
                .toList();
    }

    /** Full-replacement: the agent's knowledge base set becomes exactly {@code knowledgeBaseIds} afterward. */
    @Transactional
    public List<KnowledgeBaseResponse> replace(UUID organizationId, UUID agentId, Long userId, List<UUID> knowledgeBaseIds) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        requireAgent(organizationId, agentId);

        Set<UUID> distinctIds = new LinkedHashSet<>(knowledgeBaseIds);
        List<KnowledgeBase> resolved = distinctIds.stream()
                .map(id -> knowledgeBaseRepository.findByIdAndOrganizationId(id, organizationId)
                        .orElseThrow(KnowledgeBaseNotFoundException::new))
                .toList();

        agentKnowledgeBaseRepository.deleteByAgentId(agentId);
        resolved.forEach(kb -> agentKnowledgeBaseRepository.save(new AgentKnowledgeBase(agentId, kb.getId())));

        return resolved.stream().map(this::toResponse).toList();
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
    }

    private KnowledgeBaseResponse toResponse(KnowledgeBase knowledgeBase) {
        return new KnowledgeBaseResponse(
                knowledgeBase.getId(),
                knowledgeBase.getOrganizationId(),
                knowledgeBase.getName(),
                knowledgeBase.getDescription(),
                knowledgeBase.getCreatedAt(),
                knowledgeBase.getUpdatedAt());
    }
}
