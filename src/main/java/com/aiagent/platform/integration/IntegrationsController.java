package com.aiagent.platform.integration;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.GoogleOAuthService;
import com.aiagent.platform.crm.CrmConnectionStatus;
import com.aiagent.platform.crm.HubSpotOAuthService;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.integration.dto.IntegrationsSummaryResponse;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import com.aiagent.platform.voice.VoiceOnboardingService;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppOnboardingService;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * One read-only, organization-scoped summary of every integration this platform offers, for the
 * dashboard's Integrations page overview -- each integration's own detailed connect/disconnect/
 * configure endpoints are unchanged and still live under their own existing paths ({@code
 * /calendar/google/*}, {@code /integrations/hubspot/*}, {@code /integrations/email}). Any active
 * organization member may read this (matches every other status-only endpoint's RBAC).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/integrations")
public class IntegrationsController {

    private final OrganizationMembershipService organizationMembershipService;
    private final GoogleOAuthService googleOAuthService;
    private final HubSpotOAuthService hubSpotOAuthService;
    private final EmailProvider emailProvider;
    private final WhatsAppOnboardingService whatsAppOnboardingService;
    private final VoiceOnboardingService voiceOnboardingService;

    public IntegrationsController(
            OrganizationMembershipService organizationMembershipService,
            GoogleOAuthService googleOAuthService,
            HubSpotOAuthService hubSpotOAuthService,
            EmailProvider emailProvider,
            WhatsAppOnboardingService whatsAppOnboardingService,
            VoiceOnboardingService voiceOnboardingService) {
        this.organizationMembershipService = organizationMembershipService;
        this.googleOAuthService = googleOAuthService;
        this.hubSpotOAuthService = hubSpotOAuthService;
        this.emailProvider = emailProvider;
        this.whatsAppOnboardingService = whatsAppOnboardingService;
        this.voiceOnboardingService = voiceOnboardingService;
    }

    @GetMapping
    public ResponseEntity<IntegrationsSummaryResponse> summary(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        organizationMembershipService.getActiveMembership(organizationId, principal.getNumericId());

        String calendarStatus = googleOAuthService.getConnection(organizationId)
                .map(connection -> connection.getStatus().name())
                .orElse(CalendarConnectionStatus.NOT_CONNECTED.name());
        var crmConnection = hubSpotOAuthService.getConnection(organizationId);
        String crmStatus = crmConnection.map(connection -> connection.getStatus().name()).orElse(CrmConnectionStatus.NOT_CONNECTED.name());
        String crmProvider = crmConnection.map(connection -> connection.getProvider().name()).orElse(null);

        String whatsappStatus = whatsAppOnboardingService.getConnection(organizationId)
                .map(connection -> connection.getStatus().name())
                .orElse(WhatsAppConnectionStatus.NOT_CONNECTED.name());

        String voiceStatus = voiceOnboardingService.getConnection(organizationId)
                .map(connection -> connection.getStatus().name())
                .orElse(VoiceConnectionStatus.NOT_CONNECTED.name());

        return ResponseEntity.ok(new IntegrationsSummaryResponse(calendarStatus, crmStatus, crmProvider, emailProvider.isConfigured(), whatsappStatus, voiceStatus));
    }
}
