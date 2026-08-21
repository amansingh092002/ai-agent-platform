package com.aiagent.platform.rbac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class PermissionRepositoryTest {

    @Autowired
    private PermissionRepository permissionRepository;

    @Test
    void findByCodeReturnsMatchingPermissionAndEmptyForUnknownCode() {
        assertThat(permissionRepository.findByCode("AGENT_MANAGE"))
                .isPresent()
                .get()
                .extracting(Permission::getCode)
                .isEqualTo("AGENT_MANAGE");

        assertThat(permissionRepository.findByCode("DOES_NOT_EXIST")).isEmpty();
    }

    @Test
    void rejectsBlankCode() {
        Permission permission = new Permission();
        permission.setCode("");
        permission.setDescription("desc");

        assertThatThrownBy(() -> permissionRepository.saveAndFlush(permission))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
