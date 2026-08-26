package com.aiagent.platform.instagram;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.instagram.dto.InitiateInstagramConnectionResponse;
import com.aiagent.platform.instagram.dto.InstagramConnectionResponse;
import com.aiagent.platform.instagram.dto.SetInstagramDefaultAgentRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated Instagram channel management -- the inbound message webhook
 * and the OAuth callback are separate, public, unauthenticated endpoints (see {@code
 * InstagramWebhookController}/{@code InstagramOAuthCallbackController}), mirroring {@code
 * WhatsAppConnectionController}/{@code CalendarConnectionController} exactly. {@code /connect}
 * returns a Meta authorization URL for the frontend to redirect to, rather than accepting a code
 * directly -- see {@code InstagramOAuthService}'s Javadoc for why this integration uses a classic
 * redirect flow, unlike WhatsApp's Embedded Signup.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/instagram")
public class InstagramConnectionController {

    private final InstagramConnectionService instagramConnectionService;

    public InstagramConnectionController(InstagramConnectionService instagramConnectionService) {
        this.instagramConnectionService = instagramConnectionService;
    }

    @GetMapping
    public ResponseEntity<InstagramConnectionResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(instagramConnectionService.getStatus(organizationId, principal.getNumericId()));
    }

    @GetMapping("/status")
    public ResponseEntity<InstagramConnectionResponse> getStatusAlias(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return getStatus(principal, organizationId);
    }

    @PostMapping("/connect")
    public ResponseEntity<InitiateInstagramConnectionResponse> connect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        String authorizationUrl = instagramConnectionService.initiateConnect(organizationId, principal.getNumericId());
        return ResponseEntity.ok(new InitiateInstagramConnectionResponse(authorizationUrl));
    }

    @PutMapping("/default-agent")
    public ResponseEntity<Void> setDefaultAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody SetInstagramDefaultAgentRequest request) {
        instagramConnectionService.setDefaultAgent(organizationId, principal.getNumericId(), request.agentId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> disconnect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        instagramConnectionService.disconnect(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
