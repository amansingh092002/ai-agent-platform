package com.aiagent.platform.email;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.email.dto.EmailConfigResponse;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only: whether server-wide SMTP is configured. There is deliberately no {@code PATCH} here
 * -- SMTP is environment-driven and server-wide (see README), not a per-organization connection
 * like CRM/Calendar, so there is no per-organization state for a write endpoint to mutate. Any
 * active organization member may read this (matches the "any active member can read" pattern
 * used for calendar/CRM status).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/integrations/email")
public class EmailConfigController {

    private final OrganizationMembershipService organizationMembershipService;
    private final EmailProvider emailProvider;

    public EmailConfigController(OrganizationMembershipService organizationMembershipService, EmailProvider emailProvider) {
        this.organizationMembershipService = organizationMembershipService;
        this.emailProvider = emailProvider;
    }

    @GetMapping
    public ResponseEntity<EmailConfigResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        organizationMembershipService.getActiveMembership(organizationId, principal.getNumericId());
        return ResponseEntity.ok(new EmailConfigResponse(emailProvider.isConfigured()));
    }
}
