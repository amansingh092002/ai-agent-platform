package com.aiagent.platform.tool;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.tool.dto.AgentToolResponse;
import com.aiagent.platform.tool.dto.AvailableToolResponse;
import com.aiagent.platform.tool.dto.PatchAgentToolRequest;
import com.aiagent.platform.tool.dto.UpdateAgentToolsRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Same convention as {@link com.aiagent.platform.knowledge.AgentKnowledgeBaseController} --
 * purely additive, nested under the same {@code /api/organizations/{organizationId}/agents/{agentId}}
 * path, separate from {@link com.aiagent.platform.agent.AgentController} (agent CRUD itself).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}")
public class AgentToolController {

    private final AgentToolService agentToolService;

    public AgentToolController(AgentToolService agentToolService) {
        this.agentToolService = agentToolService;
    }

    @GetMapping("/tools")
    public ResponseEntity<List<AgentToolResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentToolService.listConfigured(organizationId, agentId, principal.getNumericId()));
    }

    @GetMapping("/available-tools")
    public ResponseEntity<List<AvailableToolResponse>> listAvailable(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentToolService.listAvailable(organizationId, agentId, principal.getNumericId()));
    }

    @PutMapping("/tools")
    public ResponseEntity<List<AgentToolResponse>> replace(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentToolsRequest request) {
        return ResponseEntity.ok(agentToolService.replace(organizationId, agentId, principal.getNumericId(), request.tools()));
    }

    @PatchMapping("/tools/{toolName}")
    public ResponseEntity<AgentToolResponse> patch(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @PathVariable String toolName,
            @RequestBody PatchAgentToolRequest request) {
        return ResponseEntity.ok(agentToolService.patch(organizationId, agentId, principal.getNumericId(), toolName, request));
    }
}
