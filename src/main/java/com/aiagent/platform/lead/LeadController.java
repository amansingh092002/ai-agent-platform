package com.aiagent.platform.lead;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.lead.dto.LeadResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only: this phase's scope is AI capture of leads (see {@code LeadCaptureTool}), not lead
 * management -- no create/update/delete endpoint exists here, matching the "foundation, not a
 * full CRM" instruction. {@code agentId} is an optional filter, not a path segment, since a lead
 * belongs to the organization first and an agent only incidentally.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/leads")
public class LeadController {

    private final LeadService leadService;

    public LeadController(LeadService leadService) {
        this.leadService = leadService;
    }

    @GetMapping
    public ResponseEntity<List<LeadResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId) {
        List<LeadResponse> response = leadService.listLeads(organizationId, agentId, principal.getNumericId()).stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(response);
    }

    private LeadResponse toResponse(Lead lead) {
        return new LeadResponse(
                lead.getId(),
                lead.getOrganizationId(),
                lead.getAgentId(),
                lead.getConversationId(),
                lead.getName(),
                lead.getEmail(),
                lead.getPhone(),
                lead.getCompany(),
                lead.getRequirement(),
                lead.getSource(),
                lead.getStatus().name(),
                lead.getCreatedAt(),
                lead.getUpdatedAt());
    }
}
