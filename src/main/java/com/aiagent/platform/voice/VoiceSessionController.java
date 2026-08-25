package com.aiagent.platform.voice;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.voice.dto.VoiceSessionResponse;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard's Calls page -- read-only, any active member (matches every other status/history listing in this codebase). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/voice/sessions")
public class VoiceSessionController {

    private final OrganizationMembershipService organizationMembershipService;
    private final VoiceSessionRepository voiceSessionRepository;

    public VoiceSessionController(OrganizationMembershipService organizationMembershipService, VoiceSessionRepository voiceSessionRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.voiceSessionRepository = voiceSessionRepository;
    }

    @GetMapping
    public ResponseEntity<PageResponse<VoiceSessionResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, Pageable pageable) {
        organizationMembershipService.getActiveMembership(organizationId, principal.getNumericId());
        return ResponseEntity.ok(PageResponse.of(
                voiceSessionRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId, pageable), VoiceSessionResponse::from));
    }
}
