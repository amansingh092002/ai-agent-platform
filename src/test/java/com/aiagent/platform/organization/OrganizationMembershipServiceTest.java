package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class OrganizationMembershipServiceTest {

    @Autowired
    private OrganizationMembershipService organizationMembershipService;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private OrganizationMemberRepository organizationMemberRepository;

    private Organization persistOrganization(String slugPrefix) {
        Organization organization = new Organization();
        organization.setName("Org " + slugPrefix);
        organization.setSlug(slugPrefix + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Role persistOrgScopedRole(Organization organization, String name) {
        Role role = new Role();
        role.setOrganizationId(organization.getId());
        role.setName(name);
        role.setDescription("test role");
        return roleRepository.saveAndFlush(role);
    }

    private Role systemRole(String name) {
        return roleRepository.findByOrganizationIdIsNullAndName(name).orElseThrow();
    }

    @Test
    void systemRoleAssignmentSucceeds() {
        Organization organizationA = persistOrganization("org-a");

        OrganizationMember member = organizationMembershipService.addMember(
                organizationA.getId(), 601L, systemRole("MEMBER").getId(), MembershipStatus.ACTIVE);

        assertThat(member.getId()).isNotNull();
        assertThat(member.getRole().getName()).isEqualTo("MEMBER");
    }

    @Test
    void sameOrganizationRoleAssignmentSucceeds() {
        Organization organizationA = persistOrganization("org-a");
        Role ownRole = persistOrgScopedRole(organizationA, "ORG_A_CUSTOM_ROLE");

        OrganizationMember member = organizationMembershipService.addMember(
                organizationA.getId(), 602L, ownRole.getId(), MembershipStatus.ACTIVE);

        assertThat(member.getRole().getId()).isEqualTo(ownRole.getId());
    }

    @Test
    void crossOrganizationRoleAssignmentRejectedByAddMember() {
        Organization organizationA = persistOrganization("org-a");
        Organization organizationB = persistOrganization("org-b");
        Role roleFromB = persistOrgScopedRole(organizationB, "ORG_B_ONLY_ROLE");

        assertThatThrownBy(() -> organizationMembershipService.addMember(
                organizationA.getId(), 603L, roleFromB.getId(), MembershipStatus.ACTIVE))
                .isInstanceOf(InvalidRoleAssignmentException.class);

        assertThat(organizationMemberRepository.existsByOrganizationIdAndUserId(organizationA.getId(), 603L))
                .isFalse();
    }

    @Test
    void sameUserCanHaveDifferentRolesInDifferentOrganizations() {
        Organization organizationA = persistOrganization("org-a");
        Organization organizationB = persistOrganization("org-b");
        long sharedUserId = 604L;

        OrganizationMember membershipInA = organizationMembershipService.addMember(
                organizationA.getId(), sharedUserId, systemRole("ADMIN").getId(), MembershipStatus.ACTIVE);
        OrganizationMember membershipInB = organizationMembershipService.addMember(
                organizationB.getId(), sharedUserId, systemRole("VIEWER").getId(), MembershipStatus.ACTIVE);

        assertThat(membershipInA.getRole().getName()).isEqualTo("ADMIN");
        assertThat(membershipInB.getRole().getName()).isEqualTo("VIEWER");
        assertThat(membershipInA.getId()).isNotEqualTo(membershipInB.getId());
    }

    @Test
    void crossOrganizationRoleAssignmentRejectedByChangeRole() {
        Organization organizationA = persistOrganization("org-a");
        Organization organizationB = persistOrganization("org-b");
        Role roleFromB = persistOrgScopedRole(organizationB, "ORG_B_ONLY_ROLE_2");

        OrganizationMember member = organizationMembershipService.addMember(
                organizationA.getId(), 605L, systemRole("VIEWER").getId(), MembershipStatus.ACTIVE);

        // changeRole(UUID, UUID) is now private (only changeRoleWithinOrganization may call it,
        // with the organization-scoping check applied first) -- exercise it through the public
        // entry point instead, which is what every real caller now goes through.
        assertThatThrownBy(() -> organizationMembershipService
                        .changeRoleWithinOrganization(organizationA.getId(), member.getId(), roleFromB.getId()))
                .isInstanceOf(InvalidRoleAssignmentException.class);

        OrganizationMember reloaded = organizationMemberRepository.findById(member.getId()).orElseThrow();
        assertThat(reloaded.getRole().getName()).isEqualTo("VIEWER");
    }
}
