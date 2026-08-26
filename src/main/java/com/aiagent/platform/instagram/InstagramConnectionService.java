package com.aiagent.platform.instagram;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.instagram.dto.InstagramConnectionResponse;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The authorization-checking facade {@link InstagramConnectionController} calls -- mirrors {@code
 * WhatsAppConnectionService}/{@code CalendarConnectionService} exactly, including reusing the
 * same {@code ORGANIZATION_MANAGE} permission (OWNER+ADMIN, not MEMBER/VIEWER) for every
 * connect/disconnect/default-agent mutation, and the existing "any active member can read"
 * pattern for status. Zero new permission codes.
 */
@Service
public class InstagramConnectionService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final InstagramOAuthService oauthService;
    private final PlanLimitService planLimitService;
    private final AgentRepository agentRepository;

    public InstagramConnectionService(
            OrganizationMembershipService organizationMembershipService,
            InstagramOAuthService oauthService,
            PlanLimitService planLimitService,
            AgentRepository agentRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.oauthService = oauthService;
        this.planLimitService = planLimitService;
        this.agentRepository = agentRepository;
    }

    /** Plan-gated (see {@code PlanLimitService}'s Javadoc). Returns the Meta authorization URL the frontend must redirect to -- never a code exchange itself, since Instagram uses a classic redirect flow (see {@code InstagramOAuthService}'s Javadoc). */
    public String initiateConnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.INSTAGRAM);
        return oauthService.initiateConnection(organizationId, callerId);
    }

    public InstagramConnectionResponse getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return oauthService.getConnection(organizationId)
                .map(InstagramConnectionResponse::from)
                .orElseGet(InstagramConnectionResponse::notConnected);
    }

    public void disconnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        oauthService.disconnect(organizationId);
    }

    /** {@code agentId} must belong to the SAME organization -- validated here, server-side, never trusting the caller's claim (see the phase's own explicit "never allow cross-tenant agent assignment" requirement). */
    public void setDefaultAgent(UUID organizationId, Long callerId, UUID agentId) {
        requireManage(organizationId, callerId);
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(InvalidInstagramAgentAssignmentException::new);
        oauthService.setDefaultAgent(organizationId, agentId);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
