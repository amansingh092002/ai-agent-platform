package com.aiagent.platform.organization;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.MemberCandidateResponse;
import com.aiagent.platform.organization.dto.OrganizationMemberResponse;
import com.aiagent.platform.organization.dto.OrganizationMembershipSelfResponse;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.organization.dto.SystemRoleResponse;
import com.aiagent.platform.organization.dto.UpdateMemberRoleRequest;
import com.aiagent.platform.organization.dto.UpdateOrganizationRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * All endpoints require authentication (enforced by {@code SecurityConfig}'s
 * {@code anyRequest().authenticated()} -- none of these paths are in its public allow-list).
 * The authenticated caller is always taken from {@link AuthenticatedUser} via
 * {@code SecurityContext}, never from a client-supplied id.
 */
@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @PostMapping
    public ResponseEntity<OrganizationResponse> createOrganization(
            @AuthenticationPrincipal AuthenticatedUser principal, @Valid @RequestBody CreateOrganizationRequest request) {
        OrganizationResponse response = organizationService.createOrganization(principal.getNumericId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<OrganizationResponse>> listMyOrganizations(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(organizationService.listMyOrganizations(principal.getNumericId()));
    }

    @GetMapping("/{organizationId}")
    public ResponseEntity<OrganizationResponse> getOrganization(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(organizationService.getOrganization(organizationId, principal.getNumericId()));
    }

    @PatchMapping("/{organizationId}")
    public ResponseEntity<OrganizationResponse> updateOrganization(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOrganizationRequest request) {
        return ResponseEntity.ok(
                organizationService.updateOrganization(organizationId, principal.getNumericId(), request));
    }

    @DeleteMapping("/{organizationId}")
    public ResponseEntity<Void> archiveOrganization(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        organizationService.archiveOrganization(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{organizationId}/members")
    public ResponseEntity<List<OrganizationMemberResponse>> listMembers(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(organizationService.listMembers(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{organizationId}/members/me")
    public ResponseEntity<OrganizationMembershipSelfResponse> getMyMembership(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(organizationService.getMyMembership(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{organizationId}/roles")
    public ResponseEntity<List<SystemRoleResponse>> listAssignableRoles(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(organizationService.listAssignableRoles(organizationId, principal.getNumericId()));
    }

    @GetMapping("/{organizationId}/members/lookup")
    public ResponseEntity<MemberCandidateResponse> findMemberCandidateByEmail(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam String email) {
        return ResponseEntity.ok(organizationService.findMemberCandidateByEmail(organizationId, principal.getNumericId(), email));
    }

    @PostMapping("/{organizationId}/members")
    public ResponseEntity<OrganizationMemberResponse> addMember(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody AddMemberRequest request) {
        OrganizationMemberResponse response =
                organizationService.addMember(organizationId, principal.getNumericId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/{organizationId}/members/{memberId}/role")
    public ResponseEntity<OrganizationMemberResponse> updateMemberRole(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID memberId,
            @Valid @RequestBody UpdateMemberRoleRequest request) {
        OrganizationMemberResponse response = organizationService.updateMemberRole(
                organizationId, memberId, principal.getNumericId(), request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{organizationId}/members/{memberId}")
    public ResponseEntity<Void> removeMember(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID memberId) {
        organizationService.removeMember(organizationId, memberId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
