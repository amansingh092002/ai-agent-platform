package com.aiagent.platform.analytics;

import com.aiagent.platform.analytics.dto.AgentBreakdownResponse;
import com.aiagent.platform.analytics.dto.ChannelBreakdownResponse;
import com.aiagent.platform.analytics.dto.CostAnalyticsResponse;
import com.aiagent.platform.analytics.dto.FunnelResponse;
import com.aiagent.platform.analytics.dto.OutcomeEventResponse;
import com.aiagent.platform.analytics.dto.OutcomeSummaryResponse;
import com.aiagent.platform.analytics.dto.OutcomeValueConfigResponse;
import com.aiagent.platform.analytics.dto.PolicyInteractionResponse;
import com.aiagent.platform.analytics.dto.UpdateOutcomeValueConfigRequest;
import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.conversation.ConversationChannel;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated, permission-protected (via {@code ANALYTICS_VIEW}/{@code
 * ORGANIZATION_MANAGE}) -- same convention as every other dashboard controller; {@link
 * OutcomeAnalyticsService} owns every authorization/tenant-scoping decision. Read-only except
 * {@link #updateValueConfig}, which writes only the organization's own explicitly-configured
 * business-value numbers (section 11), never a computed fact.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/analytics")
public class AnalyticsController {

    private final OutcomeAnalyticsService analyticsService;

    public AnalyticsController(OutcomeAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/outcomes")
    public ResponseEntity<OutcomeSummaryResponse> getSummary(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) ConversationChannel channel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getSummary(organizationId, principal.getNumericId(), agentId, channel, from, to));
    }

    @GetMapping("/funnel")
    public ResponseEntity<FunnelResponse> getFunnel(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) ConversationChannel channel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getFunnel(organizationId, principal.getNumericId(), agentId, channel, from, to));
    }

    @GetMapping("/channels")
    public ResponseEntity<java.util.List<ChannelBreakdownResponse>> getChannels(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getChannelBreakdown(organizationId, principal.getNumericId(), agentId, from, to));
    }

    @GetMapping("/agents")
    public ResponseEntity<java.util.List<AgentBreakdownResponse>> getAgents(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) ConversationChannel channel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getAgentBreakdown(organizationId, principal.getNumericId(), channel, from, to));
    }

    @GetMapping("/cost")
    public ResponseEntity<CostAnalyticsResponse> getCost(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getCost(organizationId, principal.getNumericId(), agentId, from, to));
    }

    @GetMapping("/guardrails")
    public ResponseEntity<PolicyInteractionResponse> getPolicyInteractions(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return ResponseEntity.ok(analyticsService.getPolicyInteractions(organizationId, principal.getNumericId(), agentId, from, to));
    }

    @GetMapping("/outcomes/{outcomeType}")
    public ResponseEntity<PageResponse<OutcomeEventResponse>> searchOutcomeEvents(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable OutcomeType outcomeType,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) ConversationChannel channel,
            @RequestParam(required = false) OutcomeStatus outcomeStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(PageResponse.of(analyticsService.searchOutcomeEvents(
                organizationId, principal.getNumericId(), agentId, channel, outcomeType, outcomeStatus, from, to, pageable)));
    }

    @GetMapping("/value-config")
    public ResponseEntity<OutcomeValueConfigResponse> getValueConfig(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(analyticsService.getValueConfig(organizationId, principal.getNumericId()));
    }

    @PutMapping("/value-config")
    public ResponseEntity<OutcomeValueConfigResponse> updateValueConfig(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOutcomeValueConfigRequest request) {
        return ResponseEntity.ok(analyticsService.updateValueConfig(organizationId, principal.getNumericId(), request));
    }
}
