package com.aiagent.platform.calendar;

import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.calendar.dto.CalendarConnectionResponse;
import com.aiagent.platform.calendar.dto.GoogleCalendarListItemResponse;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The authorization-checking facade {@link CalendarConnectionController}/{@code
 * GoogleOAuthCallbackController} actually call -- {@link GoogleOAuthService} itself has no
 * knowledge of organization RBAC, matching this codebase's established layering ({@code
 * AgentToolService} plays the same role in front of {@code ToolRegistry}/{@code ToolExecutor}).
 *
 * <p>Reuses the existing {@code ORGANIZATION_MANAGE} permission (OWNER+ADMIN, not MEMBER/VIEWER)
 * for every connect/disconnect/select-calendar mutation -- connecting a third-party calendar
 * integration is an organization-level decision, the same class of authority organization
 * settings already require, so no new permission code is introduced. Read-only status reuses the
 * existing "any active member can read" pattern (see {@code AgentService}). No
 * {@code @PreAuthorize}/{@code hasRole}/{@code hasAuthority} -- authorization always goes through
 * {@link OrganizationMembershipService}, exactly like every other organization-scoped service in
 * this codebase.
 */
@Service
public class CalendarConnectionService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final GoogleOAuthService googleOAuthService;
    private final PlanLimitService planLimitService;

    public CalendarConnectionService(
            OrganizationMembershipService organizationMembershipService,
            GoogleOAuthService googleOAuthService,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.googleOAuthService = googleOAuthService;
        this.planLimitService = planLimitService;
    }

    /** Plan-gated (see {@code PlanLimitService}'s Javadoc: external Calendar connection only -- internal, database-backed scheduling has no capability check anywhere and remains available on every plan). Read/list/select/disconnect are NOT plan-gated -- an already-connected calendar must remain manageable after a downgrade, matching this phase's "never destroy existing configuration" requirement. */
    public String initiateConnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.CALENDAR);
        return googleOAuthService.initiateConnection(organizationId, callerId);
    }

    public CalendarConnectionResponse getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return googleOAuthService.getConnection(organizationId)
                .map(CalendarConnectionResponse::from)
                .orElseGet(CalendarConnectionResponse::notConnected);
    }

    public List<GoogleCalendarListItemResponse> listCalendars(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        return googleOAuthService.listCalendars(organizationId).stream()
                .map(GoogleCalendarListItemResponse::from)
                .toList();
    }

    public void selectCalendar(UUID organizationId, Long callerId, String calendarId) {
        requireManage(organizationId, callerId);
        googleOAuthService.selectCalendar(organizationId, calendarId);
    }

    public void disconnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        googleOAuthService.disconnect(organizationId);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
