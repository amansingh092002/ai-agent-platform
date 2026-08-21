package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.audit.AuditLog;
import com.aiagent.platform.audit.AuditLogRepository;
import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves real PostgreSQL FK-trigger behavior, not JPA-emulated cascading: no entity in this
 * module declares a JPA {@code cascade} attribute, so every effect verified here is caused
 * entirely by the {@code ON DELETE CASCADE} / {@code ON DELETE SET NULL} / (default) {@code
 * NO ACTION} clauses in {@code V1__create_foundation_schema.sql}.
 */
@SpringBootTest
@Transactional
class OrganizationCascadeDeleteTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationMemberRepository organizationMemberRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @PersistenceContext
    private EntityManager entityManager;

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
        role.setDescription("cascade test role");
        return roleRepository.saveAndFlush(role);
    }

    private OrganizationMember persistMember(Organization organization, Role role, long userId) {
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organization);
        member.setRole(role);
        member.setUserId(userId);
        member.setStatus(MembershipStatus.ACTIVE);
        return organizationMemberRepository.saveAndFlush(member);
    }

    @Test
    void deletingOrganizationCascadesToMembersAndOrgScopedRoles_butPreservesAuditLogsWithOrganizationIdNulled() {
        Organization organization = persistOrganization("cascade-org");
        Role orgScopedRole = persistOrgScopedRole(organization, "CASCADE_TEST_ROLE");
        OrganizationMember member = persistMember(organization, orgScopedRole, 9001L);

        AuditLog log = new AuditLog();
        log.setOrganizationId(organization.getId());
        log.setAction("ORG_CREATED_FOR_CASCADE_TEST");
        AuditLog savedLog = auditLogRepository.saveAndFlush(log);

        UUID organizationId = organization.getId();
        UUID memberId = member.getId();
        UUID roleId = orgScopedRole.getId();
        UUID logId = savedLog.getId();

        // Clear the persistence context before deleting: with everything detached, Hibernate
        // has no stale managed reference (e.g. `member.organization`) left to flag during its
        // own pre-flush consistency check, so the delete below purely triggers a single
        // `DELETE FROM organizations` statement and lets Postgres's own FK triggers do 100%
        // of the cascading -- not any JPA-level cascade (none is configured on any entity).
        entityManager.clear();
        organizationRepository.deleteById(organizationId);
        organizationRepository.flush();
        entityManager.clear();

        assertThat(organizationRepository.findById(organizationId)).isEmpty();
        assertThat(organizationMemberRepository.findById(memberId)).isEmpty();
        assertThat(roleRepository.findById(roleId)).isEmpty();

        AuditLog reloadedLog = auditLogRepository.findById(logId).orElseThrow();
        assertThat(reloadedLog.getOrganizationId()).isNull();
    }

    @Test
    void deletingRoleStillReferencedByMembershipFailsWithConstraintViolation() {
        Organization organization = persistOrganization("cascade-org-blocked");
        Role inUseRole = persistOrgScopedRole(organization, "IN_USE_ROLE");
        persistMember(organization, inUseRole, 9002L);

        UUID roleId = inUseRole.getId();

        // Same reasoning as above: clear first so this purely exercises the real Postgres FK
        // check (fk_organization_members_role, NO ACTION) rather than Hibernate's own
        // in-memory consistency check against the still-managed `member` reference.
        entityManager.clear();

        assertThatThrownBy(() -> {
            roleRepository.deleteById(roleId);
            roleRepository.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
