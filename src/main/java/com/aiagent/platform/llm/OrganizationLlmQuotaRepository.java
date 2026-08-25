package com.aiagent.platform.llm;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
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

    /**
     * Used exclusively by {@code BillingService#applyPlanLimits} -- a genuine, atomic Postgres
     * upsert rather than an application-level check-then-insert-then-catch-and-retry. PostgreSQL
     * aborts an entire transaction the instant any statement inside it fails, so a caught {@code
     * DataIntegrityViolationException} followed by a retry in the SAME transaction cannot work
     * here (every subsequent statement in that transaction would be rejected too); {@code
     * ON CONFLICT ... DO UPDATE} sidesteps the problem entirely by never actually failing at the
     * SQL level in the first place. {@code excluded} is Postgres's name for the row that would
     * have been inserted -- i.e. exactly the bind parameter values below, regardless of whether
     * the conflict branch or the insert branch is what actually executes.
     *
     * <p>{@code clearAutomatically = true}: a native query's effect is invisible to Hibernate's
     * persistence-context first-level cache -- without clearing it, any {@code OrganizationLlmQuota}
     * already loaded into the current session (e.g. by an earlier read in the same transaction)
     * would keep being returned as-is by later JPQL reads, silently shadowing the row this upsert
     * just wrote.
     */
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO organization_llm_quotas "
            + "(id, organization_id, monthly_token_limit, monthly_request_limit, enabled, version, created_at, updated_at) "
            + "VALUES (gen_random_uuid(), :organizationId, :monthlyTokenLimit, :monthlyRequestLimit, true, 0, now(), now()) "
            + "ON CONFLICT (organization_id) DO UPDATE SET "
            + "monthly_token_limit = excluded.monthly_token_limit, "
            + "monthly_request_limit = excluded.monthly_request_limit, "
            + "enabled = true, "
            + "updated_at = now(), "
            + "version = organization_llm_quotas.version + 1",
            nativeQuery = true)
    void upsertPlanLimits(
            @Param("organizationId") UUID organizationId,
            @Param("monthlyTokenLimit") long monthlyTokenLimit,
            @Param("monthlyRequestLimit") int monthlyRequestLimit);
}
