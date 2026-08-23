package com.aiagent.platform.llm;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.llm.dto.UsageSummaryResponse;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code page}/{@code size} are the only paging inputs this endpoint accepts -- deliberately no
 * client-supplied {@code sort}: {@link LlmUsageRecordRepository#search} already fixes a
 * newest-first order in its JPQL, and layering an additional Spring Data {@code Sort} on top of
 * a query that already has an explicit {@code order by} clause is fragile. {@code
 * PageableDefault} therefore configures size/page only.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/usage")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    @GetMapping
    public ResponseEntity<UsageSummaryResponse> getUsage(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) LlmProviderType provider,
            @RequestParam(required = false) String model,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(usageService.getUsage(
                organizationId, principal.getNumericId(), from, to, agentId, provider, model, pageable));
    }
}
