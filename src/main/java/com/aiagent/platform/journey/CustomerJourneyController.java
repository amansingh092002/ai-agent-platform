package com.aiagent.platform.journey;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.journey.dto.CreateJourneyRequest;
import com.aiagent.platform.journey.dto.JourneyActionAttemptResponse;
import com.aiagent.platform.journey.dto.JourneyConditionEvaluationResponse;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.journey.dto.JourneyResponse;
import com.aiagent.platform.journey.dto.UpdateJourneyRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Organization-scoped journey/execution management -- RBAC via {@code JOURNEY_VIEW}/{@code JOURNEY_MANAGE}, enforced entirely inside {@link CustomerJourneyService} (never {@code @PreAuthorize}). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/journeys")
public class CustomerJourneyController {

    private final CustomerJourneyService journeyService;

    public CustomerJourneyController(CustomerJourneyService journeyService) {
        this.journeyService = journeyService;
    }

    @PostMapping
    public ResponseEntity<JourneyResponse> create(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody CreateJourneyRequest request) {
        return ResponseEntity.status(201).body(journeyService.create(organizationId, principal.getNumericId(), request));
    }

    @GetMapping
    public ResponseEntity<List<JourneyResponse>> list(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(journeyService.list(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{journeyId}")
    public ResponseEntity<JourneyResponse> get(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID journeyId) {
        return ResponseEntity.ok(journeyService.get(organizationId, principal.getNumericId(), journeyId));
    }

    @PutMapping("/{journeyId}")
    public ResponseEntity<JourneyResponse> update(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID journeyId,
            @Valid @RequestBody UpdateJourneyRequest request) {
        return ResponseEntity.ok(journeyService.update(organizationId, principal.getNumericId(), journeyId, request));
    }

    @PutMapping("/{journeyId}/enabled")
    public ResponseEntity<Void> setEnabled(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID journeyId,
            @RequestBody Map<String, Boolean> body) {
        journeyService.setEnabled(organizationId, principal.getNumericId(), journeyId, Boolean.TRUE.equals(body.get("enabled")));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/executions")
    public ResponseEntity<List<JourneyExecutionResponse>> listExecutions(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId,
            @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(journeyService.listExecutions(organizationId, principal.getNumericId(), limit));
    }

    @GetMapping("/executions/{executionId}")
    public ResponseEntity<JourneyExecutionResponse> getExecution(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID executionId) {
        return ResponseEntity.ok(journeyService.getExecution(organizationId, principal.getNumericId(), executionId));
    }

    @GetMapping("/executions/{executionId}/attempts")
    public ResponseEntity<List<JourneyActionAttemptResponse>> listActionAttempts(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID executionId) {
        return ResponseEntity.ok(journeyService.listActionAttempts(organizationId, principal.getNumericId(), executionId));
    }

    @GetMapping("/executions/{executionId}/condition-evaluations")
    public ResponseEntity<List<JourneyConditionEvaluationResponse>> listConditionEvaluations(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID executionId) {
        return ResponseEntity.ok(journeyService.listConditionEvaluations(organizationId, principal.getNumericId(), executionId));
    }

    @DeleteMapping("/executions/{executionId}")
    public ResponseEntity<Void> cancelExecution(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID executionId) {
        journeyService.cancelExecution(organizationId, principal.getNumericId(), executionId);
        return ResponseEntity.noContent().build();
    }
}
