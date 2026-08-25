package com.aiagent.platform.organization;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationMemberResponse;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.organization.dto.UpdateMemberRoleRequest;
import com.aiagent.platform.organization.dto.UpdateOrganizationRequest;
import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import jakarta.persistence.EntityNotFoundException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * REST-facing orchestration for the organization/tenant-management API: authorization
 * (via {@link OrganizationMembershipService}'s role/permission checks), DTO mapping, slug
 * generation, and organization-level lifecycle rules (archive-blocks-writes). All
 * tenant-consistency-sensitive membership mutations are delegated to
 * {@link OrganizationMembershipService} rather than touching repositories directly.
 */
@Service
public class OrganizationService {

    private static final String DEFAULT_OWNER_ROLE = "OWNER";
    private static final String PERMISSION_MEMBER_MANAGE = "MEMBER_MANAGE";
    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";
    private static final String PERMISSION_ORGANIZATION_DELETE = "ORGANIZATION_DELETE";
    private static final Pattern SLUG_SANITIZER = Pattern.compile("[^a-z0-9]+");
    private static final Pattern SLUG_TRIM = Pattern.compile("(^-|-$)");

    private final OrganizationRepository organizationRepository;
    private final OrganizationMemberRepository organizationMemberRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PlanLimitService planLimitService;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            OrganizationMemberRepository organizationMemberRepository,
            OrganizationMembershipService organizationMembershipService,
            RoleRepository roleRepository,
            UserRepository userRepository,
            PlanLimitService planLimitService) {
        this.organizationRepository = organizationRepository;
        this.organizationMemberRepository = organizationMemberRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.planLimitService = planLimitService;
    }

    @Transactional
    public OrganizationResponse createOrganization(Long creatorUserId, CreateOrganizationRequest request) {
        Organization organization = new Organization();
        organization.setName(request.name());
        organization.setSlug(generateUniqueSlug(request.name()));
        organization.setStatus(OrganizationStatus.ACTIVE);
        Organization saved = organizationRepository.save(organization);

        Role ownerRole = roleRepository.findByOrganizationIdIsNullAndName(DEFAULT_OWNER_ROLE)
                .orElseThrow(() -> new IllegalStateException("Default system role " + DEFAULT_OWNER_ROLE + " is not seeded"));
        organizationMembershipService.addMember(saved.getId(), creatorUserId, ownerRole.getId(), MembershipStatus.ACTIVE);

        return toOrganizationResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<OrganizationResponse> listMyOrganizations(Long userId) {
        return organizationMemberRepository
                .findByUserIdAndStatusWithOrganizationAndRole(userId, MembershipStatus.ACTIVE)
                .stream()
                .map(member -> toOrganizationResponse(member.getOrganization()))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrganizationResponse getOrganization(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        return toOrganizationResponse(membership.getOrganization());
    }

    @Transactional
    public OrganizationResponse updateOrganization(UUID organizationId, Long userId, UpdateOrganizationRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);

        Organization organization = membership.getOrganization();
        requireActiveOrganization(organization);

        organization.setName(request.name());
        organizationRepository.save(organization);
        return toOrganizationResponse(organization);
    }

    /** Soft-archives the organization (sets status = ARCHIVED); idempotent if already archived. Never hard-deletes. */
    @Transactional
    public void archiveOrganization(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_DELETE);

        Organization organization = membership.getOrganization();
        if (organization.getStatus() != OrganizationStatus.ARCHIVED) {
            organization.setStatus(OrganizationStatus.ARCHIVED);
            organizationRepository.save(organization);
        }
    }

    @Transactional(readOnly = true)
    public List<OrganizationMemberResponse> listMembers(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        // Eager-fetch variant (Production Hardening Phase 7): toMemberResponse reads both
        // member.getRole() and member.getOrganization(), both LAZY -- the plain findByOrganizationId
        // would issue one extra query per member for each of those.
        return organizationMemberRepository.findByOrganizationIdWithOrganizationAndRole(organizationId).stream()
                .map(this::toMemberResponse)
                .toList();
    }

    @Transactional
    public OrganizationMemberResponse addMember(UUID organizationId, Long actingUserId, AddMemberRequest request) {
        OrganizationMember callerMembership = organizationMembershipService.getActiveMembership(organizationId, actingUserId);
        organizationMembershipService.requirePermission(callerMembership, PERMISSION_MEMBER_MANAGE);
        requireActiveOrganization(callerMembership.getOrganization());
        planLimitService.requireTeamMemberCreationAllowed(organizationId);

        // Same escalation this class blocks in updateMemberRole: MEMBER_MANAGE alone (ADMIN
        // included) must not be enough to grant OWNER, whether by promoting an existing member
        // or by adding a brand new one directly as OWNER.
        Role requestedRole = roleRepository.findById(request.roleId())
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + request.roleId()));
        if (DEFAULT_OWNER_ROLE.equals(requestedRole.getName()) && !DEFAULT_OWNER_ROLE.equals(callerMembership.getRole().getName())) {
            throw new OrganizationAccessDeniedException();
        }

        if (!userRepository.existsByNumericId(request.userId())) {
            throw new EntityNotFoundException("User not found: " + request.userId());
        }
        if (organizationMemberRepository.existsByOrganizationIdAndUserId(organizationId, request.userId())) {
            throw new OrganizationConflictException("This user is already a member of the organization");
        }

        OrganizationMember created = organizationMembershipService.addMember(
                organizationId, request.userId(), request.roleId(), MembershipStatus.ACTIVE);
        return toMemberResponse(created);
    }

    @Transactional
    public OrganizationMemberResponse updateMemberRole(
            UUID organizationId, UUID memberId, Long actingUserId, UpdateMemberRoleRequest request) {
        OrganizationMember callerMembership = organizationMembershipService.getActiveMembership(organizationId, actingUserId);
        organizationMembershipService.requirePermission(callerMembership, PERMISSION_MEMBER_MANAGE);
        requireActiveOrganization(callerMembership.getOrganization());

        // MEMBER_MANAGE alone (held by both OWNER and ADMIN) is not enough to grant the OWNER
        // role itself -- otherwise any ADMIN could self-promote to OWNER via this endpoint.
        // Assigning OWNER requires the caller to already BE an OWNER; there is no dedicated
        // "is owner" permission in the seed data, so this is a deliberate, explicit role-name
        // check rather than a permission-code lookup (unlike the ORGANIZATION_MANAGE/DELETE
        // checks elsewhere in this class).
        Role targetRole = roleRepository.findById(request.roleId())
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + request.roleId()));
        if (DEFAULT_OWNER_ROLE.equals(targetRole.getName()) && !DEFAULT_OWNER_ROLE.equals(callerMembership.getRole().getName())) {
            throw new OrganizationAccessDeniedException();
        }

        OrganizationMember updated =
                organizationMembershipService.changeRoleWithinOrganization(organizationId, memberId, request.roleId());
        return toMemberResponse(updated);
    }

    @Transactional
    public void removeMember(UUID organizationId, UUID memberId, Long actingUserId) {
        OrganizationMember callerMembership = organizationMembershipService.getActiveMembership(organizationId, actingUserId);
        organizationMembershipService.requirePermission(callerMembership, PERMISSION_MEMBER_MANAGE);
        requireActiveOrganization(callerMembership.getOrganization());

        organizationMembershipService.removeMember(organizationId, memberId);
    }

    private void requireActiveOrganization(Organization organization) {
        if (organization.getStatus() != OrganizationStatus.ACTIVE) {
            throw new OrganizationConflictException("This organization is archived and cannot be modified");
        }
    }

    private String generateUniqueSlug(String name) {
        String base = SLUG_TRIM.matcher(SLUG_SANITIZER.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("-")).replaceAll("");
        if (base.isBlank()) {
            base = "org";
        }
        String candidate = base;
        int suffix = 1;
        while (organizationRepository.existsBySlug(candidate)) {
            suffix++;
            candidate = base + "-" + suffix;
        }
        return candidate;
    }

    private OrganizationResponse toOrganizationResponse(Organization organization) {
        return new OrganizationResponse(
                organization.getId(),
                organization.getName(),
                organization.getSlug(),
                organization.getStatus().name(),
                organization.getCreatedAt(),
                organization.getUpdatedAt());
    }

    private OrganizationMemberResponse toMemberResponse(OrganizationMember member) {
        return new OrganizationMemberResponse(
                member.getId(),
                member.getOrganization().getId(),
                member.getUserId(),
                member.getRole().getId(),
                member.getRole().getName(),
                member.getStatus().name(),
                member.getCreatedAt(),
                member.getUpdatedAt());
    }
}
