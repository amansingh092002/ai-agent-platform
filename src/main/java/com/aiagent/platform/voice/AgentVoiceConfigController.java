package com.aiagent.platform.voice;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.voice.dto.AgentVoiceConfigResponse;
import com.aiagent.platform.voice.dto.UpdateAgentVoiceConfigRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/voice-config")
public class AgentVoiceConfigController {

    private final AgentVoiceConfigService agentVoiceConfigService;

    public AgentVoiceConfigController(AgentVoiceConfigService agentVoiceConfigService) {
        this.agentVoiceConfigService = agentVoiceConfigService;
    }

    @GetMapping
    public ResponseEntity<AgentVoiceConfigResponse> getConfig(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentVoiceConfigService.getConfig(organizationId, agentId, principal.getNumericId()));
    }

    @PutMapping
    public ResponseEntity<AgentVoiceConfigResponse> updateConfig(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentVoiceConfigRequest request) {
        return ResponseEntity.ok(agentVoiceConfigService.updateConfig(organizationId, agentId, principal.getNumericId(), request));
    }
}
