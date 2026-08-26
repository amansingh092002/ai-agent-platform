package com.aiagent.platform.approval;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

    List<ApprovalRequest> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<ApprovalRequest> findByOrganizationIdAndStatusOrderByCreatedAtDesc(UUID organizationId, ApprovalStatus status);

    /** Scoped by organizationId too, not just id -- a cross-tenant approvalId must be indistinguishable from a nonexistent one. */
    Optional<ApprovalRequest> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Phase O's "approval-required actions" / "denied actions" analytics (section 22) -- read directly from this EXISTING table, never a duplicated outcome-event copy of it. */
    @Query("select a.status as status, count(a) as count from ApprovalRequest a "
            + "where a.organizationId = :organizationId "
            + "and (:agentId is null or a.agentId = :agentId) "
            + "and (cast(:from as timestamp) is null or a.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or a.createdAt <= :to) "
            + "group by a.status")
    List<ApprovalStatusCountProjection> countByStatusInRange(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
