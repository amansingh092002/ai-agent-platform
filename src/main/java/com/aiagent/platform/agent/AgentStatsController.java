package com.aiagent.platform.agent;

import com.aiagent.platform.agent.dto.AgentStatsResponse;
import com.aiagent.platform.agent.dto.EmbedConfigResponse;
import com.aiagent.platform.auth.AuthenticatedUser;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Separate from {@link AgentController} (which owns agent CRUD) so that controller's existing,
 * working endpoints are never touched by this phase -- purely additive dashboard reads nested
 * under the same {@code /api/organizations/{organizationId}/agents/{agentId}} path.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}")
public class AgentStatsController {

    private final AgentStatsService agentStatsService;

    public AgentStatsController(AgentStatsService agentStatsService) {
        this.agentStatsService = agentStatsService;
    }

    @GetMapping("/stats")
    public ResponseEntity<AgentStatsResponse> getStats(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentStatsService.getStats(organizationId, agentId, principal.getNumericId()));
    }

    @GetMapping("/embed-config")
    public ResponseEntity<EmbedConfigResponse> getEmbedConfig(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentStatsService.getEmbedConfig(organizationId, agentId, principal.getNumericId()));
    }
}
