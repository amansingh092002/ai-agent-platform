package com.aiagent.platform.rbac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RbacSeedDataTest {

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Test
    void allFourSystemRolesAreSeeded() {
        assertThat(roleRepository.findByOrganizationIdIsNullAndName("OWNER")).isPresent();
        assertThat(roleRepository.findByOrganizationIdIsNullAndName("ADMIN")).isPresent();
        assertThat(roleRepository.findByOrganizationIdIsNullAndName("MEMBER")).isPresent();
        assertThat(roleRepository.findByOrganizationIdIsNullAndName("VIEWER")).isPresent();
    }

    @Test
    void ownerRoleHasEveryPermission() {
        Role owner = roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow();
        long totalPermissions = permissionRepository.count();

        assertThat(owner.getPermissions()).hasSize((int) totalPermissions);
    }

    @Test
    void adminRoleLacksOrganizationDeletePermission() {
        Role admin = roleRepository.findByOrganizationIdIsNullAndName("ADMIN").orElseThrow();

        assertThat(admin.getPermissions())
                .extracting(Permission::getCode)
                .doesNotContain("ORGANIZATION_DELETE");
    }

    @Test
    void viewerRoleHasOnlyViewPermissions() {
        Role viewer = roleRepository.findByOrganizationIdIsNullAndName("VIEWER").orElseThrow();

        assertThat(viewer.getPermissions())
                .isNotEmpty()
                .allSatisfy(permission -> assertThat(permission.getCode()).endsWith("_VIEW"));
    }

    @Test
    void systemRoleNamesMustBeUnique() {
        Role duplicateOwner = new Role();
        duplicateOwner.setName("OWNER");
        duplicateOwner.setDescription("duplicate system role");

        assertThatThrownBy(() -> roleRepository.saveAndFlush(duplicateOwner))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void permissionCodeMustBeUnique() {
        Permission duplicate = new Permission();
        duplicate.setCode("AGENT_MANAGE");
        duplicate.setDescription("duplicate permission code");

        assertThatThrownBy(() -> permissionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
