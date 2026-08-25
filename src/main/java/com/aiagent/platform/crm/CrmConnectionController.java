package com.aiagent.platform.crm;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.crm.dto.CrmConnectionResponse;
import com.aiagent.platform.crm.dto.ConnectHubSpotResponse;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated HubSpot integration management -- the OAuth callback itself
 * is a separate, public, unauthenticated endpoint (see {@code HubSpotOAuthCallbackController}),
 * mirroring {@code CalendarConnectionController}/{@code GoogleOAuthCallbackController} exactly.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/integrations/hubspot")
public class CrmConnectionController {

    private final CrmConnectionService crmConnectionService;

    public CrmConnectionController(CrmConnectionService crmConnectionService) {
        this.crmConnectionService = crmConnectionService;
    }

    @GetMapping
    public ResponseEntity<CrmConnectionResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(crmConnectionService.getStatus(organizationId, principal.getNumericId()));
    }

    @GetMapping("/connect")
    public ResponseEntity<ConnectHubSpotResponse> connect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        String authorizationUrl = crmConnectionService.initiateConnect(organizationId, principal.getNumericId());
        return ResponseEntity.ok(new ConnectHubSpotResponse(authorizationUrl));
    }

    @DeleteMapping
    public ResponseEntity<Void> disconnect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        crmConnectionService.disconnect(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
