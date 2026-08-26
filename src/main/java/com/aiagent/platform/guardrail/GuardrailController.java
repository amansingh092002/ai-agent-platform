package com.aiagent.platform.guardrail;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.guardrail.dto.AgentGuardrailPolicyResponse;
import com.aiagent.platform.guardrail.dto.OrganizationGuardrailPolicyResponse;
import com.aiagent.platform.guardrail.dto.UpdateAgentGuardrailPolicyRequest;
import com.aiagent.platform.guardrail.dto.UpdateOrganizationGuardrailPolicyRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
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
 * Organization-scoped, authenticated, permission-protected -- same convention as every other
 * dashboard controller in this codebase; {@link GuardrailService} owns every authorization/
 * tenant-scoping decision. Reads reflect platform defaults when no override row exists (never a
 * 404 for "not yet configured").
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/guardrails")
public class GuardrailController {

    private final GuardrailService guardrailService;

    public GuardrailController(GuardrailService guardrailService) {
        this.guardrailService = guardrailService;
    }

    @GetMapping
    public ResponseEntity<OrganizationGuardrailPolicyResponse> getOrganizationPolicy(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        Optional<OrganizationGuardrailPolicy> policy = guardrailService.getOrganizationPolicy(organizationId, principal.getNumericId());
        return ResponseEntity.ok(policy.map(this::toResponse).orElse(emptyOrganizationResponse()));
    }

    @PutMapping
    public ResponseEntity<OrganizationGuardrailPolicyResponse> updateOrganizationPolicy(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOrganizationGuardrailPolicyRequest request) {
        OrganizationGuardrailPolicy updated = guardrailService.updateOrganizationPolicy(
                organizationId, principal.getNumericId(),
                new GuardrailService.OrganizationPolicyUpdate(
                        request.blockedTopics(), request.escalationTopics(), toAction(request.piiAction()), request.forbiddenOutputPhrases(),
                        request.requiredDisclaimer(), request.maxResponseLength(), request.maxEmailRecipients(), request.blockedEmailDomains(),
                        request.transferToHumanEnabled(), request.businessHoursEnabled(), request.businessHoursStart(), request.businessHoursEnd(),
                        request.businessHoursTimezone(), request.requireApprovalForAllTools(), toAction(request.promptInjectionAction())));
        return ResponseEntity.ok(toResponse(updated));
    }

    @GetMapping("/agents/{agentId}")
    public ResponseEntity<AgentGuardrailPolicyResponse> getAgentPolicy(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId) {
        Optional<AgentGuardrailPolicy> policy = guardrailService.getAgentPolicy(organizationId, agentId, principal.getNumericId());
        return ResponseEntity.ok(policy.map(this::toResponse).orElse(emptyAgentResponse()));
    }

    @PutMapping("/agents/{agentId}")
    public ResponseEntity<AgentGuardrailPolicyResponse> updateAgentPolicy(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentGuardrailPolicyRequest request) {
        AgentGuardrailPolicy updated = guardrailService.updateAgentPolicy(
                organizationId, agentId, principal.getNumericId(),
                new GuardrailService.AgentPolicyUpdate(
                        request.blockedTopics(), request.escalationTopics(), toAction(request.piiAction()), request.maxResponseLength(),
                        request.requireApprovalForAllTools(), request.transferToHumanEnabled()));
        return ResponseEntity.ok(toResponse(updated));
    }

    private PolicyDecisionAction toAction(String value) {
        return value == null ? null : PolicyDecisionAction.valueOf(value);
    }

    private OrganizationGuardrailPolicyResponse toResponse(OrganizationGuardrailPolicy policy) {
        return new OrganizationGuardrailPolicyResponse(
                guardrailService.readList(policy.getBlockedTopicsJson()), guardrailService.readList(policy.getEscalationTopicsJson()),
                nameOrNull(policy.getPiiAction()), guardrailService.readList(policy.getForbiddenOutputPhrasesJson()),
                policy.getRequiredDisclaimer(), policy.getMaxResponseLength(), policy.getMaxEmailRecipients(),
                guardrailService.readList(policy.getBlockedEmailDomainsJson()), policy.getTransferToHumanEnabled(),
                policy.getBusinessHoursEnabled(), policy.getBusinessHoursStart(), policy.getBusinessHoursEnd(),
                policy.getBusinessHoursTimezone(), policy.getRequireApprovalForAllTools(), nameOrNull(policy.getPromptInjectionAction()));
    }

    private OrganizationGuardrailPolicyResponse emptyOrganizationResponse() {
        return new OrganizationGuardrailPolicyResponse(List.of(), List.of(), null, List.of(), null, null, null, List.of(), null, null, null, null, null, null, null);
    }

    private AgentGuardrailPolicyResponse toResponse(AgentGuardrailPolicy policy) {
        return new AgentGuardrailPolicyResponse(
                guardrailService.readList(policy.getBlockedTopicsJson()), guardrailService.readList(policy.getEscalationTopicsJson()),
                nameOrNull(policy.getPiiAction()), policy.getMaxResponseLength(), policy.getRequireApprovalForAllTools(),
                policy.getTransferToHumanEnabled());
    }

    private AgentGuardrailPolicyResponse emptyAgentResponse() {
        return new AgentGuardrailPolicyResponse(List.of(), List.of(), null, null, null, null);
    }

    private String nameOrNull(PolicyDecisionAction action) {
        return action == null ? null : action.name();
    }
}
