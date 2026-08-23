package com.aiagent.platform.widget;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.widget.dto.UpdateWidgetConfigRequest;
import com.aiagent.platform.widget.dto.WidgetConfigResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nested under an organization's agent, matching {@link com.aiagent.platform.agent.AgentController}'s
 * and {@link com.aiagent.platform.agent.AgentStatsController}'s exact path convention -- every
 * method resolves the caller from {@link AuthenticatedUser} via {@code SecurityContext}, never
 * from a client-supplied id.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/widget")
public class WidgetController {

    private final WidgetService widgetService;

    public WidgetController(WidgetService widgetService) {
        this.widgetService = widgetService;
    }

    @GetMapping
    public ResponseEntity<WidgetConfigResponse> getWidget(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(widgetService.getWidget(organizationId, agentId, principal.getNumericId()));
    }

    @PatchMapping
    public ResponseEntity<WidgetConfigResponse> updateWidget(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateWidgetConfigRequest request) {
        return ResponseEntity.ok(widgetService.updateWidget(organizationId, agentId, principal.getNumericId(), request));
    }

    @PostMapping("/enable")
    public ResponseEntity<WidgetConfigResponse> enable(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(widgetService.setEnabled(organizationId, agentId, principal.getNumericId(), true));
    }

    @PostMapping("/disable")
    public ResponseEntity<WidgetConfigResponse> disable(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId) {
        return ResponseEntity.ok(widgetService.setEnabled(organizationId, agentId, principal.getNumericId(), false));
    }
}
