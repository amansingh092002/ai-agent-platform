package com.aiagent.platform.organization;

import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import jakarta.persistence.EntityNotFoundException;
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

    @Transactional
    public OrganizationMember changeRole(UUID membershipId, UUID roleId) {
        OrganizationMember member = organizationMemberRepository.findById(membershipId)
                .orElseThrow(() -> new EntityNotFoundException("Organization member not found: " + membershipId));
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new EntityNotFoundException("Role not found: " + roleId));

        assertRoleAssignable(member.getOrganization(), role);

        member.setRole(role);
        return organizationMemberRepository.save(member);
    }

    private void assertRoleAssignable(Organization organization, Role role) {
        boolean isSystemRole = role.getOrganizationId() == null;
        boolean belongsToSameOrganization = organization.getId().equals(role.getOrganizationId());

        if (!isSystemRole && !belongsToSameOrganization) {
            throw new InvalidRoleAssignmentException(organization.getId(), role.getId());
        }
    }
}
