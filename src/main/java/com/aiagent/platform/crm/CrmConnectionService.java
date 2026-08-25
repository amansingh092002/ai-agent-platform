package com.aiagent.platform.crm;

import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.crm.dto.CrmConnectionResponse;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The authorization-checking facade {@code CrmConnectionController} calls -- mirrors {@code
 * CalendarConnectionService} exactly, including reusing the same {@code ORGANIZATION_MANAGE}
 * permission (OWNER+ADMIN, not MEMBER/VIEWER) for every connect/disconnect mutation, and the
 * existing "any active member can read" pattern for status. Zero new permission codes.
 */
@Service
public class CrmConnectionService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final HubSpotOAuthService hubSpotOAuthService;
    private final PlanLimitService planLimitService;

    public CrmConnectionService(
            OrganizationMembershipService organizationMembershipService,
            HubSpotOAuthService hubSpotOAuthService,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.hubSpotOAuthService = hubSpotOAuthService;
        this.planLimitService = planLimitService;
    }

    /** Plan-gated (see {@code PlanLimitService}'s Javadoc). Read/disconnect are NOT plan-gated -- an already-connected CRM must remain manageable after a downgrade. */
    public String initiateConnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.CRM);
        return hubSpotOAuthService.initiateConnection(organizationId, callerId);
    }

    public CrmConnectionResponse getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return hubSpotOAuthService.getConnection(organizationId)
                .map(CrmConnectionResponse::from)
                .orElseGet(CrmConnectionResponse::notConnected);
    }

    public void disconnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        hubSpotOAuthService.disconnect(organizationId);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
