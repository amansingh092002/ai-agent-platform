package com.aiagent.platform.approval;

import com.aiagent.platform.approval.dto.ApprovalActionResponse;
import com.aiagent.platform.approval.dto.ApprovalDetailResponse;
import com.aiagent.platform.approval.dto.ApprovalSummaryResponse;
import com.aiagent.platform.approval.dto.RejectApprovalRequest;
import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.tool.ToolRegistry;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Organization-scoped, authenticated, permission-protected -- same convention as every other
 * dashboard controller in this codebase (resolve caller from {@link AuthenticatedUser}, let
 * {@link ApprovalService} own every authorization/tenant-scoping decision). Replay-safety for
 * approve/reject comes entirely from {@link ApprovalService}'s {@code PENDING}-only compare-and-set
 * -- a second call against an already-decided approval always fails with a safe 409, never a
 * silent no-op or a second execution.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/approvals")
public class ApprovalController {

    private final ApprovalService approvalService;
    private final ToolRegistry toolRegistry;
    private final ObjectMapper objectMapper;

    public ApprovalController(ApprovalService approvalService, ToolRegistry toolRegistry, ObjectMapper objectMapper) {
        this.approvalService = approvalService;
        this.toolRegistry = toolRegistry;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public ResponseEntity<List<ApprovalSummaryResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) ApprovalStatus status) {
        List<ApprovalSummaryResponse> response = approvalService.listApprovals(organizationId, principal.getNumericId(), status).stream()
                .map(this::toSummary)
                .toList();
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{approvalId}")
    public ResponseEntity<ApprovalDetailResponse> get(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID approvalId) {
        ApprovalRequest approval = approvalService.getApproval(organizationId, approvalId, principal.getNumericId());
        return ResponseEntity.ok(toDetail(approval));
    }

    @PostMapping("/{approvalId}/approve")
    public ResponseEntity<ApprovalActionResponse> approve(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID approvalId) {
        ApprovalOutcome outcome = approvalService.approve(organizationId, approvalId, principal.getNumericId());
        return ResponseEntity.ok(toActionResponse(outcome));
    }

    @PostMapping("/{approvalId}/reject")
    public ResponseEntity<ApprovalActionResponse> reject(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID approvalId,
            @Valid @RequestBody(required = false) RejectApprovalRequest request) {
        String reason = request == null ? null : request.reason();
        ApprovalOutcome outcome = approvalService.reject(organizationId, approvalId, principal.getNumericId(), reason);
        return ResponseEntity.ok(toActionResponse(outcome));
    }

    private ApprovalActionResponse toActionResponse(ApprovalOutcome outcome) {
        ChatMessageResponse message = outcome.message() == null ? null : toMessageResponse(outcome.message());
        return new ApprovalActionResponse(outcome.approvalId(), outcome.state(), message, outcome.chainedApprovalId(), outcome.safeMessage());
    }

    private ChatMessageResponse toMessageResponse(ConversationMessage message) {
        return new ChatMessageResponse(message.getId(), message.getRole().name(), message.getContent(), message.getCreatedAt());
    }

    private ApprovalSummaryResponse toSummary(ApprovalRequest approval) {
        return new ApprovalSummaryResponse(
                approval.getId(),
                approval.getOrganizationId(),
                approval.getAgentId(),
                approval.getConversationId(),
                approval.getToolName(),
                resolveRiskLevel(approval.getToolName()),
                approval.getStatus().name(),
                summarize(approval.getRequestedArgumentsJson()),
                approval.getCreatedAt(),
                approval.getReviewedBy(),
                approval.getReviewedAt(),
                approval.getExpiresAt());
    }

    private ApprovalDetailResponse toDetail(ApprovalRequest approval) {
        return new ApprovalDetailResponse(
                approval.getId(),
                approval.getOrganizationId(),
                approval.getAgentId(),
                approval.getConversationId(),
                approval.getToolName(),
                resolveRiskLevel(approval.getToolName()),
                approval.getStatus().name(),
                summarize(approval.getRequestedArgumentsJson()),
                approval.getRequestedArgumentsJson(),
                approval.getCreatedAt(),
                approval.getReviewedBy(),
                approval.getReviewedAt(),
                approval.getRejectionReason(),
                approval.getExecutionResultJson(),
                approval.getExecutedAt(),
                approval.getExpiresAt());
    }

    private String resolveRiskLevel(String toolName) {
        return toolRegistry.get(toolName).map(tool -> tool.metadata().riskLevel().name()).orElse("UNKNOWN");
    }

    /** A small, generic "key: value, key2: value2" rendering of the (already-redacted) arguments -- never raw nested JSON, but also never any per-tool special-casing. */
    private String summarize(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return "(no arguments)";
        }
        try {
            JsonNode node = objectMapper.readTree(argumentsJson);
            if (!node.isObject()) {
                return "(unavailable)";
            }
            StringBuilder summary = new StringBuilder();
            for (String field : node.propertyNames()) {
                if (!summary.isEmpty()) {
                    summary.append(", ");
                }
                JsonNode value = node.get(field);
                String rendered = value.isTextual() ? value.asString() : value.toString();
                summary.append(field).append(": ").append(truncate(rendered, 60));
                if (summary.length() > 200) {
                    break;
                }
            }
            return summary.length() > 200 ? summary.substring(0, 200) + "..." : summary.toString();
        } catch (RuntimeException ex) {
            return "(unavailable)";
        }
    }

    private String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) + "..." : value;
    }
}
