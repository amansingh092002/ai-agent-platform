package com.aiagent.platform.journey;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.journey.dto.EnableLeadIntakeRequest;
import com.aiagent.platform.journey.dto.LeadIntakeKeyResponse;
import com.aiagent.platform.journey.dto.LeadIntakeStatusResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/lead-intake")
public class LeadIntakeManagementController {

    private final LeadIntakeService leadIntakeService;

    public LeadIntakeManagementController(LeadIntakeService leadIntakeService) {
        this.leadIntakeService = leadIntakeService;
    }

    @GetMapping
    public ResponseEntity<LeadIntakeStatusResponse> getStatus(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(leadIntakeService.getStatus(organizationId, principal.getNumericId())
                .map(c -> new LeadIntakeStatusResponse(c.getStatus() == LeadIntakeCredentialStatus.ENABLED, c.getDefaultAgentId()))
                .orElseGet(LeadIntakeStatusResponse::notEnabled));
    }

    @PostMapping
    public ResponseEntity<LeadIntakeKeyResponse> enable(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody EnableLeadIntakeRequest request) {
        return ResponseEntity.ok(new LeadIntakeKeyResponse(leadIntakeService.enable(organizationId, principal.getNumericId(), request.defaultAgentId())));
    }

    @DeleteMapping
    public ResponseEntity<Void> disable(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        leadIntakeService.disable(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
