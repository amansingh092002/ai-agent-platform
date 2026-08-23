package com.aiagent.platform.agent;

import com.aiagent.platform.agent.dto.AgentStatsResponse;
import com.aiagent.platform.agent.dto.EmbedConfigResponse;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.llm.UsageRequestStatus;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dashboard-only read aggregation over an agent's conversations/messages/usage. Deliberately a
 * separate service (not added to {@link AgentService}, which owns agent CRUD) so the existing,
 * already-tested CRUD flows stay untouched. Every number here comes from a single DB-side
 * aggregation query (see {@link ConversationRepository#countByAgentId}, {@link
 * ConversationMessageRepository#countByAgentId}, {@link LlmUsageRecordRepository#sumTotalTokensByAgentId})
 * -- never a full scan of a conversation's messages in application memory.
 */
@Service
public class AgentStatsService {

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final LlmUsageRecordRepository usageRecordRepository;

    public AgentStatsService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository,
            LlmUsageRecordRepository usageRecordRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.usageRecordRepository = usageRecordRepository;
    }

    @Transactional(readOnly = true)
    public AgentStatsResponse getStats(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireAgent(organizationId, agentId);

        long totalConversations = conversationRepository.countByAgentId(agentId);
        long activeConversations = conversationRepository.countByAgentIdAndStatus(agentId, ConversationStatus.ACTIVE);
        long totalMessages = conversationMessageRepository.countByAgentId(agentId);
        long totalTokens = usageRecordRepository.sumTotalTokensByAgentId(agentId);
        long successfulRequests = usageRecordRepository.countByAgentIdAndStatus(agentId, UsageRequestStatus.SUCCESS);
        long failedRequests = usageRecordRepository.countByAgentIdAndStatus(agentId, UsageRequestStatus.FAILURE);

        return new AgentStatsResponse(
                agentId, totalConversations, activeConversations, totalMessages, totalTokens, successfulRequests, failedRequests);
    }

    @Transactional(readOnly = true)
    public EmbedConfigResponse getEmbedConfig(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        Agent agent = requireAgent(organizationId, agentId);
        return new EmbedConfigResponse(agent.getId(), agent.getStatus() == AgentStatus.ACTIVE);
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
    }
}
