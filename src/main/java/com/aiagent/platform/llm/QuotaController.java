package com.aiagent.platform.llm;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.llm.dto.QuotaResponse;
import com.aiagent.platform.llm.dto.UpdateQuotaRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/organizations/{organizationId}/quota")
public class QuotaController {

    private final QuotaService quotaService;

    public QuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @GetMapping
    public ResponseEntity<QuotaResponse> getQuota(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(quotaService.getQuota(organizationId, principal.getNumericId()));
    }

    @PatchMapping
    public ResponseEntity<QuotaResponse> updateQuota(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateQuotaRequest request) {
        return ResponseEntity.ok(quotaService.updateQuota(organizationId, principal.getNumericId(), request));
    }
}
