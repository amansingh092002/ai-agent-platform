package com.aiagent.platform.agent.template;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only vertical-template metadata for the "create from a template" convenience -- see {@link
 * AgentTemplateCatalog}'s Javadoc for why there is no write path here at all: picking a template
 * only pre-fills the SAME agent-creation / tool-assignment / voice-config forms a user could fill
 * in by hand, so any active member may read this (the same "read is open, write is gated"
 * convention as every other metadata-only endpoint in this codebase).
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agent-templates")
public class AgentTemplateController {

    private final OrganizationMembershipService organizationMembershipService;

    public AgentTemplateController(OrganizationMembershipService organizationMembershipService) {
        this.organizationMembershipService = organizationMembershipService;
    }

    @GetMapping
    public ResponseEntity<List<AgentTemplate>> listTemplates(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        organizationMembershipService.getActiveMembership(organizationId, principal.getNumericId());
        return ResponseEntity.ok(AgentTemplateCatalog.list());
    }

    @GetMapping("/{key}")
    public ResponseEntity<AgentTemplate> getTemplate(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable AgentTemplateKey key) {
        organizationMembershipService.getActiveMembership(organizationId, principal.getNumericId());
        return ResponseEntity.ok(AgentTemplateCatalog.get(key).orElseThrow(AgentTemplateNotFoundException::new));
    }
}
