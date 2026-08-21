package com.aiagent.platform.rbac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RoleRepositoryTest {

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @PersistenceContext
    private EntityManager entityManager;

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
    void findByOrganizationIdIsNullReturnsOnlySystemRoles() {
        List<Role> systemRoles = roleRepository.findByOrganizationIdIsNull();

        assertThat(systemRoles).isNotEmpty();
        assertThat(systemRoles).allSatisfy(role -> assertThat(role.getOrganizationId()).isNull());
        assertThat(systemRoles).extracting(Role::getName).contains("OWNER", "ADMIN", "MEMBER", "VIEWER");
    }

    @Test
    void findByOrganizationIdReturnsOnlyThatOrganizationsRoles() {
        Organization organizationA = persistOrganization("role-org-a");
        Organization organizationB = persistOrganization("role-org-b");
        Role roleInA = roleRepository.saveAndFlush(newRole(organizationA.getId(), "ORG_A_ROLE"));
        roleRepository.saveAndFlush(newRole(organizationB.getId(), "ORG_B_ROLE"));

        List<Role> rolesOfA = roleRepository.findByOrganizationId(organizationA.getId());

        assertThat(rolesOfA).extracting(Role::getId).containsExactly(roleInA.getId());
    }

    @Test
    void findByOrganizationIdAndNameReturnsExactMatchAndEmptyOtherwise() {
        Organization organization = persistOrganization("role-org-named");
        Role role = roleRepository.saveAndFlush(newRole(organization.getId(), "SCOPED_ROLE"));

        assertThat(roleRepository.findByOrganizationIdAndName(organization.getId(), "SCOPED_ROLE"))
                .isPresent()
                .get()
                .extracting(Role::getId)
                .isEqualTo(role.getId());

        assertThat(roleRepository.findByOrganizationIdAndName(organization.getId(), "NON_EXISTENT_ROLE"))
                .isEmpty();
    }

    @Test
    void findWithPermissionsByIdEagerlyInitializesPermissionsCollection() {
        Role owner = roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow();
        UUID ownerId = owner.getId();
        entityManager.clear();

        Role loaded = roleRepository.findWithPermissionsById(ownerId).orElseThrow();

        assertThat(Hibernate.isInitialized(loaded.getPermissions())).isTrue();
        assertThat(loaded.getPermissions()).isNotEmpty();
    }

    @Test
    void plainFindByIdLeavesPermissionsLazy() {
        Role owner = roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow();
        UUID ownerId = owner.getId();
        entityManager.clear();

        Role loaded = roleRepository.findById(ownerId).orElseThrow();

        assertThat(Hibernate.isInitialized(loaded.getPermissions())).isFalse();
    }

    @Test
    void rejectsBlankName() {
        Role role = new Role();
        role.setName("");
        role.setDescription("desc");

        assertThatThrownBy(() -> roleRepository.saveAndFlush(role))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
