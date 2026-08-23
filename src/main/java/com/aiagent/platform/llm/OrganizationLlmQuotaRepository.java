package com.aiagent.platform.llm;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrganizationLlmQuotaRepository extends JpaRepository<OrganizationLlmQuota, UUID> {

    Optional<OrganizationLlmQuota> findByOrganizationId(UUID organizationId);

    /**
     * Row-locks the quota ({@code SELECT ... FOR UPDATE}) for the duration of the caller's
     * transaction. Used exclusively by {@code LlmUsageGuard}'s pre-provider-call check-and-reserve
     * step: without this lock, two concurrent requests for the same organization can both read
     * "under limit" before either's usage reservation is visible to the other, letting both
     * proceed and bypassing the configured limit. The lock is held only across the short
     * check-and-reserve transaction -- released well before any (network-bound) provider call.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from OrganizationLlmQuota q where q.organizationId = :organizationId")
    Optional<OrganizationLlmQuota> findByOrganizationIdForUpdate(@Param("organizationId") UUID organizationId);
}
