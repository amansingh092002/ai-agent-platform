package com.aiagent.platform.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class AuditLogRepositoryTest {

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Test
    void persistsAuditLogWithJsonMetadataAndCreatedTimestamp() {
        Organization organization = new Organization();
        organization.setName("Audit Org");
        organization.setSlug("audit-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        Organization savedOrganization = organizationRepository.saveAndFlush(organization);

        AuditLog log = new AuditLog();
        log.setOrganizationId(savedOrganization.getId());
        log.setUserId(42L);
        log.setAction("ORGANIZATION_CREATED");
        log.setResourceType("ORGANIZATION");
        log.setResourceId(savedOrganization.getId());
        log.setMetadata("{\"plan\":\"free\"}");

        AuditLog saved = auditLogRepository.saveAndFlush(log);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();

        AuditLog reloaded = auditLogRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getMetadata()).contains("free");
    }

    @Test
    void allowsNullOrganizationAndUserForSystemLevelEvents() {
        AuditLog log = new AuditLog();
        log.setAction("SYSTEM_STARTUP");

        AuditLog saved = auditLogRepository.saveAndFlush(log);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getOrganizationId()).isNull();
        assertThat(saved.getUserId()).isNull();
    }

    @Test
    void findByOrganizationIdOrderByCreatedAtDescReturnsOnlyThatOrganizationsLogsNewestFirst() throws InterruptedException {
        Organization organization = new Organization();
        organization.setName("Order Test Org");
        organization.setSlug("order-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        Organization savedOrganization = organizationRepository.saveAndFlush(organization);

        AuditLog first = new AuditLog();
        first.setOrganizationId(savedOrganization.getId());
        first.setAction("FIRST_EVENT");
        auditLogRepository.saveAndFlush(first);

        Thread.sleep(10); // guarantee a distinguishable created_at for a reliable ORDER BY assertion

        AuditLog second = new AuditLog();
        second.setOrganizationId(savedOrganization.getId());
        second.setAction("SECOND_EVENT");
        auditLogRepository.saveAndFlush(second);

        AuditLog otherOrgLog = new AuditLog();
        otherOrgLog.setAction("UNRELATED_EVENT");
        auditLogRepository.saveAndFlush(otherOrgLog);

        List<AuditLog> logs = auditLogRepository.findByOrganizationIdOrderByCreatedAtDesc(savedOrganization.getId());

        assertThat(logs).extracting(AuditLog::getAction).containsExactly("SECOND_EVENT", "FIRST_EVENT");
    }

    @Test
    void findByUserIdOrderByCreatedAtDescReturnsOnlyThatUsersLogsNewestFirst() throws InterruptedException {
        long userId = 55001L;

        AuditLog first = new AuditLog();
        first.setUserId(userId);
        first.setAction("USER_FIRST_EVENT");
        auditLogRepository.saveAndFlush(first);

        Thread.sleep(10);

        AuditLog second = new AuditLog();
        second.setUserId(userId);
        second.setAction("USER_SECOND_EVENT");
        auditLogRepository.saveAndFlush(second);

        AuditLog otherUserLog = new AuditLog();
        otherUserLog.setUserId(55002L);
        otherUserLog.setAction("OTHER_USER_EVENT");
        auditLogRepository.saveAndFlush(otherUserLog);

        List<AuditLog> logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId);

        assertThat(logs).extracting(AuditLog::getAction).containsExactly("USER_SECOND_EVENT", "USER_FIRST_EVENT");
    }

    @Test
    void rejectsBlankAction() {
        AuditLog log = new AuditLog();
        log.setAction("");

        assertThatThrownBy(() -> auditLogRepository.saveAndFlush(log))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
