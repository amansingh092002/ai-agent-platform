package com.aiagent.platform.whatsapp;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.whatsapp.dto.WhatsAppConnectionResponse;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The authorization-checking facade {@link WhatsAppConnectionController} calls -- mirrors {@code
 * CalendarConnectionService}/{@code CrmConnectionService} exactly, including reusing the same
 * {@code ORGANIZATION_MANAGE} permission (OWNER+ADMIN, not MEMBER/VIEWER) for every
 * connect/disconnect/default-agent mutation, and the existing "any active member can read"
 * pattern for status. Zero new permission codes.
 */
@Service
public class WhatsAppConnectionService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final WhatsAppOnboardingService onboardingService;
    private final PlanLimitService planLimitService;
    private final AgentRepository agentRepository;

    public WhatsAppConnectionService(
            OrganizationMembershipService organizationMembershipService,
            WhatsAppOnboardingService onboardingService,
            PlanLimitService planLimitService,
            AgentRepository agentRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.onboardingService = onboardingService;
        this.planLimitService = planLimitService;
        this.agentRepository = agentRepository;
    }

    /** Plan-gated (see {@code PlanLimitService}'s Javadoc). Read/disconnect/default-agent are NOT plan-gated -- an already-connected WhatsApp number must remain manageable after a downgrade. */
    public void connect(UUID organizationId, Long callerId, String code, String phoneNumberId, String businessAccountId) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.WHATSAPP);
        onboardingService.connect(organizationId, code, phoneNumberId, businessAccountId);
    }

    public WhatsAppConnectionResponse getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return onboardingService.getConnection(organizationId)
                .map(WhatsAppConnectionResponse::from)
                .orElseGet(WhatsAppConnectionResponse::notConnected);
    }

    public void disconnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        onboardingService.disconnect(organizationId);
    }

    /** {@code agentId} must belong to the SAME organization -- validated here, server-side, never trusting the caller's claim (see the phase's own explicit "never allow cross-tenant agent assignment" requirement). */
    public void setDefaultAgent(UUID organizationId, Long callerId, UUID agentId) {
        requireManage(organizationId, callerId);
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(InvalidWhatsAppAgentAssignmentException::new);
        onboardingService.setDefaultAgent(organizationId, agentId);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
