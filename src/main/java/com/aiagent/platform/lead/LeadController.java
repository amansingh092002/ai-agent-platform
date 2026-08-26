package com.aiagent.platform.lead;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.lead.dto.LeadResponse;
import com.aiagent.platform.lead.dto.UpdateLeadStatusRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mostly read-only: this phase's original scope was AI capture of leads (see {@code
 * LeadCaptureTool}), not lead management -- {@code agentId} is an optional filter, not a path
 * segment, since a lead belongs to the organization first and an agent only incidentally. Phase O
 * adds exactly one write -- {@link #updateStatus} -- the minimum needed for {@code
 * LeadStatus#QUALIFIED} to be a reachable, genuinely trusted transition for Outcome Analytics to
 * observe (see {@code OutcomeType}'s Javadoc); this is still not a full CRM (no required fields,
 * no assignment, no notes/activity timeline).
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

    @PatchMapping("/{leadId}/status")
    public ResponseEntity<LeadResponse> updateStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID leadId,
            @Valid @RequestBody UpdateLeadStatusRequest request) {
        Lead lead = leadService.updateStatus(organizationId, leadId, principal.getNumericId(), LeadStatus.valueOf(request.status()));
        return ResponseEntity.ok(toResponse(lead));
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
