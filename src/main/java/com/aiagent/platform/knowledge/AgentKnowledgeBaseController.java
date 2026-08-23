package com.aiagent.platform.knowledge;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateAgentKnowledgeBasesRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Separate from {@link com.aiagent.platform.agent.AgentController} (which owns agent CRUD), same
 * convention as {@link com.aiagent.platform.agent.AgentStatsController} -- purely additive,
 * nested under the same {@code /api/organizations/{organizationId}/agents/{agentId}} path.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/knowledge-bases")
public class AgentKnowledgeBaseController {

    private final AgentKnowledgeBaseService agentKnowledgeBaseService;

    public AgentKnowledgeBaseController(AgentKnowledgeBaseService agentKnowledgeBaseService) {
        this.agentKnowledgeBaseService = agentKnowledgeBaseService;
    }

    @GetMapping
    public ResponseEntity<List<KnowledgeBaseResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(agentKnowledgeBaseService.list(organizationId, agentId, principal.getNumericId()));
    }

    @PutMapping
    public ResponseEntity<List<KnowledgeBaseResponse>> replace(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentKnowledgeBasesRequest request) {
        List<KnowledgeBaseResponse> response = agentKnowledgeBaseService.replace(
                organizationId, agentId, principal.getNumericId(), request.knowledgeBaseIds());
        return ResponseEntity.ok(response);
    }
}
