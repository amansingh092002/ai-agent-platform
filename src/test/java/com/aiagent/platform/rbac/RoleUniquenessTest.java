package com.aiagent.platform.rbac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RoleUniquenessTest {

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    private Organization persistOrganization(String slugPrefix) {
        Organization organization = new Organization();
        organization.setName("Org " + slugPrefix);
        organization.setSlug(slugPrefix + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Role newRole(UUID organizationId, String name) {
        Role role = new Role();
        role.setOrganizationId(organizationId);
        role.setName(name);
        role.setDescription("test role");
        return role;
    }

    @Test
    void systemRoleNamesMustBeUnique() {
        roleRepository.saveAndFlush(newRole(null, "DUPLICATE_SYSTEM_ROLE"));

        assertThatThrownBy(() -> roleRepository.saveAndFlush(newRole(null, "DUPLICATE_SYSTEM_ROLE")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sameRoleNameAllowedAcrossDifferentOrganizations() {
        Organization organizationA = persistOrganization("uniq-org-a");
        Organization organizationB = persistOrganization("uniq-org-b");

        Role roleInA = roleRepository.saveAndFlush(newRole(organizationA.getId(), "SHARED_NAME"));
        Role roleInB = roleRepository.saveAndFlush(newRole(organizationB.getId(), "SHARED_NAME"));

        assertThat(roleInA.getId()).isNotEqualTo(roleInB.getId());
        assertThat(roleInA.getName()).isEqualTo(roleInB.getName());
    }

    @Test
    void duplicateRoleNameWithinSameOrganizationIsRejected() {
        Organization organization = persistOrganization("uniq-org-c");
        roleRepository.saveAndFlush(newRole(organization.getId(), "DUPLICATE_ORG_ROLE"));

        assertThatThrownBy(() -> roleRepository.saveAndFlush(newRole(organization.getId(), "DUPLICATE_ORG_ROLE")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
