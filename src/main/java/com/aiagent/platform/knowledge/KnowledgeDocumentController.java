package com.aiagent.platform.knowledge;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.knowledge.dto.KnowledgeDocumentResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Nested under an organization's knowledge base, matching {@link KnowledgeBaseController}'s exact path/authorization convention. */
@RestController
@RequestMapping("/api/organizations/{organizationId}/knowledge-bases/{knowledgeBaseId}/documents")
public class KnowledgeDocumentController {

    private final KnowledgeDocumentService knowledgeDocumentService;

    public KnowledgeDocumentController(KnowledgeDocumentService knowledgeDocumentService) {
        this.knowledgeDocumentService = knowledgeDocumentService;
    }

    @PostMapping
    public ResponseEntity<KnowledgeDocumentResponse> uploadDocument(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId,
            @RequestParam("file") MultipartFile file) {
        KnowledgeDocumentResponse response =
                knowledgeDocumentService.uploadDocument(organizationId, knowledgeBaseId, principal.getNumericId(), file);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<KnowledgeDocumentResponse>> listDocuments(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId) {
        return ResponseEntity.ok(knowledgeDocumentService.listDocuments(organizationId, knowledgeBaseId, principal.getNumericId()));
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<KnowledgeDocumentResponse> getDocument(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId,
            @PathVariable UUID documentId) {
        return ResponseEntity.ok(
                knowledgeDocumentService.getDocument(organizationId, knowledgeBaseId, documentId, principal.getNumericId()));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> deleteDocument(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID knowledgeBaseId,
            @PathVariable UUID documentId) {
        knowledgeDocumentService.deleteDocument(organizationId, knowledgeBaseId, documentId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
