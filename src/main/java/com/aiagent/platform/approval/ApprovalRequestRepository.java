package com.aiagent.platform.approval;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

    List<ApprovalRequest> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<ApprovalRequest> findByOrganizationIdAndStatusOrderByCreatedAtDesc(UUID organizationId, ApprovalStatus status);

    /** Scoped by organizationId too, not just id -- a cross-tenant approvalId must be indistinguishable from a nonexistent one. */
    Optional<ApprovalRequest> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
