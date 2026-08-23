package com.aiagent.platform.organization;

import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import jakarta.persistence.EntityNotFoundException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the tenant-consistency invariant for assigning a {@link Role} to an
 * {@link OrganizationMember}: the role must either be a system role
 * ({@code organization_id IS NULL}) or belong to the same organization as the member.
 * This is the entry point future APIs must go through to create/update memberships,
 * rather than saving {@link OrganizationMember} directly.
 */
@Service
public class OrganizationMembershipService {

    private static final String OWNER_ROLE_NAME = "OWNER";

    private final OrganizationRepository organizationRepository;
    private final RoleRepository roleRepository;
    private final OrganizationMemberRepository organizationMemberRepository;

    public OrganizationMembershipService(
            OrganizationRepository organizationRepository,
            RoleRepository roleRepository,
            OrganizationMemberRepository organizationMemberRepository) {
        this.organizationRepository = organizationRepository;
        this.roleRepository = roleRepository;
        this.organizationMemberRepository = organizationMemberRepository;
    }

    @Transactional
    public OrganizationMember addMember(UUID organizationId, Long userId, UUID roleId, MembershipStatus status) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new EntityNotFoundException("Organization not found: " + organizationId));
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + roleId));

        assertRoleAssignable(organization, role);

        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organization);
        member.setUserId(userId);
        member.setRole(role);
        member.setStatus(status);
        return organizationMemberRepository.save(member);
    }

    /**
     * Private: its only legitimate caller is {@link #changeRoleWithinOrganization}, which
     * applies the organization-scoping check first. It was already effectively relying on that
     * caller's transaction boundary (a same-class {@code this.changeRole(...)} call never went
     * through the Spring proxy that {@code @Transactional} needs), so dropping the now-dead
     * annotation here is a cleanup, not a behavior change -- {@code changeRoleWithinOrganization}
     * remains the single real transaction boundary for this operation.
     */
    private OrganizationMember changeRole(UUID membershipId, UUID roleId) {
        OrganizationMember member = organizationMemberRepository.findById(membershipId)
                .orElseThrow(() -> new EntityNotFoundException("Organization member not found: " + membershipId));
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + roleId));

        assertRoleAssignable(member.getOrganization(), role);

        // A member can only ever be replaced *away* from OWNER if they aren't the org's last
        // active owner -- reassigning OWNER back to OWNER (a no-op) is always harmless and
        // skipped here so it isn't needlessly blocked.
        if (!OWNER_ROLE_NAME.equals(role.getName()) && isLastActiveOwner(member)) {
            throw new OrganizationConflictException(
                    "Cannot change the role of the last owner of an organization; transfer ownership to another member first");
        }

        member.setRole(role);
        return organizationMemberRepository.save(member);
    }

    /** Resolves the caller's active membership in an organization, or throws (org doesn't exist or caller isn't a member -- indistinguishable). */
    @Transactional(readOnly = true)
    public OrganizationMember getActiveMembership(UUID organizationId, Long userId) {
        return organizationMemberRepository.findByOrganizationIdAndUserId(organizationId, userId)
                .filter(member -> member.getStatus() == MembershipStatus.ACTIVE)
                .orElseThrow(OrganizationNotFoundException::new);
    }

    /** Resolves a membership by id, scoped to the given organization -- a membership id from a different org is treated as not found. */
    @Transactional(readOnly = true)
    public OrganizationMember getMembershipInOrganization(UUID organizationId, UUID membershipId) {
        OrganizationMember member = organizationMemberRepository.findById(membershipId)
                .orElseThrow(OrganizationNotFoundException::new);
        if (!member.getOrganization().getId().equals(organizationId)) {
            throw new OrganizationNotFoundException();
        }
        return member;
    }

    /** Shared by any org-scoped domain service (agents, and future ones) that must block writes once an organization is archived. */
    public void requireActiveOrganization(Organization organization) {
        if (organization.getStatus() != OrganizationStatus.ACTIVE) {
            throw new OrganizationConflictException("This organization is archived and cannot be modified");
        }
    }

    /** Checks the membership's role for a specific seeded permission code (e.g. {@code MEMBER_MANAGE}), not a hardcoded role name. */
    @Transactional(readOnly = true)
    public void requirePermission(OrganizationMember membership, String permissionCode) {
        Role role = roleRepository.findWithPermissionsById(membership.getRole().getId())
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + membership.getRole().getId()));
        boolean hasPermission = role.getPermissions().stream()
                .anyMatch(permission -> permission.getCode().equals(permissionCode));
        if (!hasPermission) {
            throw new OrganizationAccessDeniedException();
        }
    }

    /** Same tenant-scoping guarantee as {@link #getMembershipInOrganization}, then delegates to the existing, unchanged {@link #changeRole}. */
    @Transactional
    public OrganizationMember changeRoleWithinOrganization(UUID organizationId, UUID membershipId, UUID roleId) {
        getMembershipInOrganization(organizationId, membershipId);
        return changeRole(membershipId, roleId);
    }

    /** Removes a membership, refusing to remove an organization's last active OWNER. */
    @Transactional
    public void removeMember(UUID organizationId, UUID membershipId) {
        OrganizationMember target = getMembershipInOrganization(organizationId, membershipId);

        if (isLastActiveOwner(target)) {
            throw new OrganizationConflictException(
                    "Cannot remove the last owner of an organization; transfer ownership first");
        }

        organizationMemberRepository.delete(target);
    }

    /**
     * True if {@code member} is currently an active OWNER and is the organization's only one.
     * Row-locks every active-OWNER membership of the organization ({@code SELECT ... FOR
     * UPDATE}, see {@link OrganizationMemberRepository#findByOrganizationIdAndRoleNameAndStatusForUpdate})
     * for the remainder of the caller's transaction, so two concurrent calls for the same
     * organization (e.g. removing/demoting two different owners at once) are serialized rather
     * than both independently observing "more than one owner left" and both proceeding.
     */
    private boolean isLastActiveOwner(OrganizationMember member) {
        if (member.getStatus() != MembershipStatus.ACTIVE || !OWNER_ROLE_NAME.equals(member.getRole().getName())) {
            return false;
        }
        List<OrganizationMember> activeOwners = organizationMemberRepository
                .findByOrganizationIdAndRoleNameAndStatusForUpdate(
                        member.getOrganization().getId(), OWNER_ROLE_NAME, MembershipStatus.ACTIVE);
        return activeOwners.size() <= 1;
    }

    private void assertRoleAssignable(Organization organization, Role role) {
        boolean isSystemRole = role.getOrganizationId() == null;
        boolean belongsToSameOrganization = organization.getId().equals(role.getOrganizationId());

        if (!isSystemRole && !belongsToSameOrganization) {
            throw new InvalidRoleAssignmentException(organization.getId(), role.getId());
        }
    }
}
