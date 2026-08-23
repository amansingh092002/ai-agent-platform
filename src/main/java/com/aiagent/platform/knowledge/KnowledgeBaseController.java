package com.aiagent.platform.knowledge;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateKnowledgeBaseRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nested under an organization: every path carries {@code organizationId}, and every method
 * resolves the caller from {@link AuthenticatedUser} via {@code SecurityContext} -- never from a
 * client-supplied id -- before {@link KnowledgeBaseService} verifies membership/permission/
 * scoping. Matches {@link com.aiagent.platform.agent.AgentController}'s exact convention.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/knowledge-bases")
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;

    public KnowledgeBaseController(KnowledgeBaseService knowledgeBaseService) {
        this.knowledgeBaseService = knowledgeBaseService;
    }

    @PostMapping
    public ResponseEntity<KnowledgeBaseResponse> createKnowledgeBase(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody CreateKnowledgeBaseRequest request) {
        KnowledgeBaseResponse response = knowledgeBaseService.createKnowledgeBase(organizationId, principal.getNumericId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<KnowledgeBaseResponse>> listKnowledgeBases(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(knowledgeBaseService.listKnowledgeBases(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{knowledgeBaseId}")
    public ResponseEntity<KnowledgeBaseResponse> getKnowledgeBase(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId) {
        return ResponseEntity.ok(knowledgeBaseService.getKnowledgeBase(organizationId, knowledgeBaseId, principal.getNumericId()));
    }

    @PatchMapping("/{knowledgeBaseId}")
    public ResponseEntity<KnowledgeBaseResponse> updateKnowledgeBase(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId,
            @Valid @RequestBody UpdateKnowledgeBaseRequest request) {
        KnowledgeBaseResponse response =
                knowledgeBaseService.updateKnowledgeBase(organizationId, knowledgeBaseId, principal.getNumericId(), request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{knowledgeBaseId}")
    public ResponseEntity<Void> deleteKnowledgeBase(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId) {
        knowledgeBaseService.deleteKnowledgeBase(organizationId, knowledgeBaseId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
