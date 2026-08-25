package com.aiagent.platform.whatsapp;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.whatsapp.dto.ConnectWhatsAppRequest;
import com.aiagent.platform.whatsapp.dto.SetWhatsAppDefaultAgentRequest;
import com.aiagent.platform.whatsapp.dto.WhatsAppConnectionResponse;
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
 * Organization-scoped, authenticated WhatsApp channel management -- the inbound message webhook
 * itself is a separate, public, unauthenticated pair of endpoints (see {@code
 * WhatsAppWebhookController}), mirroring {@code CalendarConnectionController}/{@code
 * CrmConnectionController} exactly. {@code /connect} takes Meta's Embedded Signup {@code code}
 * directly in the request body rather than redirecting anywhere -- see {@code
 * WhatsAppOnboardingService}'s Javadoc for why this integration has no public OAuth callback at
 * all.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/whatsapp")
public class WhatsAppConnectionController {

    private final WhatsAppConnectionService whatsAppConnectionService;

    public WhatsAppConnectionController(WhatsAppConnectionService whatsAppConnectionService) {
        this.whatsAppConnectionService = whatsAppConnectionService;
    }

    @GetMapping
    public ResponseEntity<WhatsAppConnectionResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(whatsAppConnectionService.getStatus(organizationId, principal.getNumericId()));
    }

    @PostMapping("/connect")
    public ResponseEntity<Void> connect(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody ConnectWhatsAppRequest request) {
        whatsAppConnectionService.connect(organizationId, principal.getNumericId(), request.code(), request.phoneNumberId(), request.businessAccountId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/default-agent")
    public ResponseEntity<Void> setDefaultAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody SetWhatsAppDefaultAgentRequest request) {
        whatsAppConnectionService.setDefaultAgent(organizationId, principal.getNumericId(), request.agentId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> disconnect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        whatsAppConnectionService.disconnect(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
