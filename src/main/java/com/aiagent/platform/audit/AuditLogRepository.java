package com.aiagent.platform.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    List<AuditLog> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId);
}
