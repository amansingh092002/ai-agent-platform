package com.aiagent.platform.agent;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentStatusRequest;
import com.aiagent.platform.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nested under an organization: every path carries {@code organizationId}, and every method
 * resolves the caller from {@link AuthenticatedUser} via {@code SecurityContext} -- never from
 * a client-supplied id -- before {@link AgentService} verifies membership/permission/scoping.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents")
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @PostMapping
    public ResponseEntity<AgentResponse> createAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody CreateAgentRequest request) {
        AgentResponse response = agentService.createAgent(organizationId, principal.getNumericId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<AgentResponse>> listAgents(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) AgentStatus status) {
        return ResponseEntity.ok(agentService.listAgents(organizationId, principal.getNumericId(), status));
    }

    @GetMapping("/{agentId}")
    public ResponseEntity<AgentResponse> getAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentService.getAgent(organizationId, agentId, principal.getNumericId()));
    }

    @PatchMapping("/{agentId}")
    public ResponseEntity<AgentResponse> updateAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentRequest request) {
        AgentResponse response =
                agentService.updateAgent(organizationId, agentId, principal.getNumericId(), request);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{agentId}/status")
    public ResponseEntity<AgentResponse> updateAgentStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentStatusRequest request) {
        AgentResponse response =
                agentService.updateAgentStatus(organizationId, agentId, principal.getNumericId(), request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{agentId}")
    public ResponseEntity<Void> archiveAgent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        agentService.archiveAgent(organizationId, agentId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
