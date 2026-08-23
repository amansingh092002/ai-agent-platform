package com.aiagent.platform.dashboard;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.dashboard.dto.DashboardOverviewResponse;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Composes the dashboard landing-page summary purely by reusing existing, already-tested
 * infrastructure: {@link OrganizationMembershipService} for tenant resolution (never a second
 * authorization mechanism), and the same {@link LlmUsageRecordRepository} monthly-usage queries
 * {@code LlmUsageGuard} itself uses for quota checks (never a duplicate usage-aggregation path).
 */
@Service
public class DashboardService {

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final LlmUsageRecordRepository usageRecordRepository;
    private final OrganizationLlmQuotaRepository quotaRepository;

    public DashboardService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            LlmUsageRecordRepository usageRecordRepository,
            OrganizationLlmQuotaRepository quotaRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.usageRecordRepository = usageRecordRepository;
        this.quotaRepository = quotaRepository;
    }

    @Transactional(readOnly = true)
    public DashboardOverviewResponse getOverview(UUID organizationId, Long userId) {
        // Not a member (or the organization doesn't exist) -> 404, indistinguishable, exactly
        // like every other org-scoped read in this codebase. This is what keeps a caller from
        // ever seeing summary data for an organization they don't belong to.
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        Organization organization = membership.getOrganization();

        long totalAgents = agentRepository.countByOrganizationId(organizationId);
        long activeAgents = agentRepository.countByOrganizationIdAndStatus(organizationId, AgentStatus.ACTIVE);
        long totalConversations = conversationRepository.countByOrganizationId(organizationId);

        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        long currentMonthTokenUsage = usageRecordRepository.sumTotalTokensByOrganizationIdSince(organizationId, startOfMonth);
        long currentMonthRequestUsage =
                usageRecordRepository.countByOrganizationIdAndCreatedAtGreaterThanEqual(organizationId, startOfMonth);

        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElse(null);

        return new DashboardOverviewResponse(
                toOrganizationResponse(organization),
                membership.getRole().getName(),
                totalAgents,
                activeAgents,
                totalConversations,
                currentMonthTokenUsage,
                currentMonthRequestUsage,
                quota != null ? quota.getMonthlyTokenLimit() : null,
                quota != null ? quota.getMonthlyRequestLimit() : null);
    }

    private OrganizationResponse toOrganizationResponse(Organization organization) {
        return new OrganizationResponse(
                organization.getId(),
                organization.getName(),
                organization.getSlug(),
                organization.getStatus().name(),
                organization.getCreatedAt(),
                organization.getUpdatedAt());
    }
}
