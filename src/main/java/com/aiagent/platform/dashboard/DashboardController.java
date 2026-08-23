package com.aiagent.platform.dashboard;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.dashboard.dto.DashboardOverviewResponse;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A user can belong to more than one organization (see {@code OrganizationController#listMyOrganizations}),
 * so "the currently authenticated user's active organization" cannot mean an implicit singleton
 * -- {@code organizationId} is a required query parameter (there is no natural path segment for
 * it under {@code /api/dashboard}), resolved against the caller's own membership via {@link
 * com.aiagent.platform.organization.OrganizationMembershipService} exactly like every other
 * org-scoped endpoint. A caller who isn't an active member of the given organization gets 404,
 * never organization data they don't belong to.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/overview")
    public ResponseEntity<DashboardOverviewResponse> overview(
            @AuthenticationPrincipal AuthenticatedUser principal, @RequestParam UUID organizationId) {
        return ResponseEntity.ok(dashboardService.getOverview(organizationId, principal.getNumericId()));
    }
}
