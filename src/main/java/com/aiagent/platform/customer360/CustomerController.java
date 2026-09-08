package com.aiagent.platform.customer360;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.customer360.dto.CustomerProfileResponse;
import com.aiagent.platform.customer360.dto.CustomerTimelineResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/customers")
public class CustomerController {

    private final Customer360Service customer360Service;

    public CustomerController(Customer360Service customer360Service) {
        this.customer360Service = customer360Service;
    }

    @GetMapping
    public ResponseEntity<List<Customer>> list(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(customer360Service.list(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<CustomerProfileResponse> getProfile(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID customerId) {
        return ResponseEntity.ok(customer360Service.getProfile(organizationId, principal.getNumericId(), customerId));
    }

    @GetMapping("/{customerId}/timeline")
    public ResponseEntity<CustomerTimelineResponse> getTimeline(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(customer360Service.getTimeline(organizationId, principal.getNumericId(), customerId, page, size));
    }
}
