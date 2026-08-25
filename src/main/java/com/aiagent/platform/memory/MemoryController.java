package com.aiagent.platform.memory;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.memory.dto.AgentMemoryResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, read + delete only (see the phase's own "do not necessarily expose direct
 * arbitrary memory editing" guidance) -- there is deliberately no PUT/PATCH to edit a memory's
 * value in place; correcting a fact means deleting it (the customer can then simply restate it,
 * which re-creates it through the normal, audited {@code save_memory} tool path).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/memories")
public class MemoryController {

    private final MemoryService memoryService;

    public MemoryController(MemoryService memoryService) {
        this.memoryService = memoryService;
    }

    @GetMapping
    public ResponseEntity<List<AgentMemoryResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        List<AgentMemoryResponse> memories = memoryService.listForAgent(organizationId, agentId, principal.getNumericId())
                .stream()
                .map(AgentMemoryResponse::from)
                .toList();
        return ResponseEntity.ok(memories);
    }

    @DeleteMapping("/{memoryId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @PathVariable UUID memoryId) {
        memoryService.deleteById(organizationId, agentId, memoryId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
