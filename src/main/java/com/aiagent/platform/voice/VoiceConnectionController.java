package com.aiagent.platform.voice;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.voice.dto.ConnectVoiceRequest;
import com.aiagent.platform.voice.dto.SetVoiceDefaultAgentRequest;
import com.aiagent.platform.voice.dto.SetVoiceTransferNumberRequest;
import com.aiagent.platform.voice.dto.VoiceConnectionResponse;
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

/** Organization-scoped, authenticated Voice channel management -- mirrors {@code WhatsAppConnectionController} exactly. */
@RestController
@RequestMapping("/api/organizations/{organizationId}/voice")
public class VoiceConnectionController {

    private final VoiceConnectionService voiceConnectionService;

    public VoiceConnectionController(VoiceConnectionService voiceConnectionService) {
        this.voiceConnectionService = voiceConnectionService;
    }

    @GetMapping
    public ResponseEntity<VoiceConnectionResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(voiceConnectionService.getStatus(organizationId, principal.getNumericId()));
    }

    @PostMapping("/connect")
    public ResponseEntity<Void> connect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody ConnectVoiceRequest request) {
        voiceConnectionService.connect(organizationId, principal.getNumericId(), request.phoneNumber());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/default-agent")
    public ResponseEntity<Void> setDefaultAgent(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody SetVoiceDefaultAgentRequest request) {
        voiceConnectionService.setDefaultAgent(organizationId, principal.getNumericId(), request.agentId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/transfer-number")
    public ResponseEntity<Void> setTransferNumber(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @RequestBody SetVoiceTransferNumberRequest request) {
        voiceConnectionService.setTransferNumber(organizationId, principal.getNumericId(), request.transferPhoneNumber());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        voiceConnectionService.disconnect(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
