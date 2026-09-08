package com.aiagent.platform.admin;

import com.aiagent.platform.admin.dto.ClientDetailResponse;
import com.aiagent.platform.admin.dto.ClientSummaryResponse;
import com.aiagent.platform.admin.dto.CreateClientRequest;
import com.aiagent.platform.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform administration: create/list/inspect client organizations. Every method requires
 * authentication (enforced by {@code SecurityConfig}) AND {@code platformRole == ADMIN}, checked
 * server-side by {@link ClientOnboardingService} itself -- never only by whether this route was
 * reachable from the frontend (see the phase's own "frontend route hiding is NOT security"
 * requirement).
 */
@RestController
@RequestMapping("/api/admin/clients")
public class AdminClientController {

    private final ClientOnboardingService clientOnboardingService;

    public AdminClientController(ClientOnboardingService clientOnboardingService) {
        this.clientOnboardingService = clientOnboardingService;
    }

    @PostMapping
    public ResponseEntity<ClientSummaryResponse> createClient(
            @AuthenticationPrincipal AuthenticatedUser principal, @Valid @RequestBody CreateClientRequest request) {
        ClientSummaryResponse response = clientOnboardingService.createClient(principal.getNumericId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<ClientSummaryResponse>> listClients(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(clientOnboardingService.listClients(principal.getNumericId()));
    }

    @GetMapping("/{organizationId}")
    public ResponseEntity<ClientDetailResponse> getClientDetail(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(clientOnboardingService.getClientDetail(principal.getNumericId(), organizationId));
    }
}
