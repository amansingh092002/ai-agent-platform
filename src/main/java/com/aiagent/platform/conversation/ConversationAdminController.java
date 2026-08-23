package com.aiagent.platform.conversation;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.conversation.dto.ConversationDetailResponse;
import com.aiagent.platform.conversation.dto.ConversationSummaryResponse;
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
 * Dashboard read access to conversations. Distinct from {@code ChatController}, which is the
 * unauthenticated, write-side public chat endpoint -- this controller never accepts writes.
 *
 * <p>Only {@code page}/{@code size} are accepted for paging -- no client-supplied {@code sort}:
 * {@link ConversationRepository#search} already fixes a newest-first order in its JPQL, matching
 * {@link com.aiagent.platform.llm.UsageController}'s identical reasoning.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/conversations")
public class ConversationAdminController {

    private final ConversationAdminService conversationAdminService;

    public ConversationAdminController(ConversationAdminService conversationAdminService) {
        this.conversationAdminService = conversationAdminService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<ConversationSummaryResponse>> listConversations(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) ConversationStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(conversationAdminService.listConversations(
                organizationId, principal.getNumericId(), agentId, status, from, to, pageable));
    }

    @GetMapping("/{conversationId}")
    public ResponseEntity<ConversationDetailResponse> getConversation(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID conversationId) {
        return ResponseEntity.ok(
                conversationAdminService.getConversation(organizationId, conversationId, principal.getNumericId()));
    }
}
