package com.aiagent.platform.journey;

import com.aiagent.platform.journey.dto.ExternalLeadIntakeRequest;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public, unauthenticated-by-Spring-Security generic lead intake endpoint (sections 18/19) --
 * "unauthenticated" only in the Spring Security sense (see {@code SecurityConfig}'s permit-all
 * entry, mirroring every other public webhook endpoint); {@link LeadIntakeService#intake} performs
 * its OWN credential verification via the {@code Authorization: Bearer <key>} header, which is the
 * ONLY thing that determines which organization a lead belongs to (section 19) -- never a request
 * body field.
 */
@RestController
public class LeadIntakeController {

    private final LeadIntakeService leadIntakeService;

    public LeadIntakeController(LeadIntakeService leadIntakeService) {
        this.leadIntakeService = leadIntakeService;
    }

    @PostMapping("/api/public/lead-intake")
    public ResponseEntity<Map<String, UUID>> intake(
            @org.springframework.web.bind.annotation.RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader,
            @Valid @RequestBody ExternalLeadIntakeRequest request) {
        String apiKey = authorizationHeader.startsWith("Bearer ") ? authorizationHeader.substring("Bearer ".length()) : authorizationHeader;
        UUID leadId = leadIntakeService.intake(apiKey, request.source(), request.name(), request.phone(), request.email(), request.externalId());
        return ResponseEntity.status(201).body(Map.of("leadId", leadId));
    }
}
