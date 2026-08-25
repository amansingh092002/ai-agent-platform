package com.aiagent.platform.billing;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrganizationBillingRepository extends JpaRepository<OrganizationBilling, UUID> {

    Optional<OrganizationBilling> findByOrganizationId(UUID organizationId);

    Optional<OrganizationBilling> findByStripeCustomerId(String stripeCustomerId);

    Optional<OrganizationBilling> findByStripeSubscriptionId(String stripeSubscriptionId);

    /**
     * Row-locks the billing record for the duration of the caller's transaction -- used by {@code
     * BillingService}'s find-or-create paths (checkout, plan application from a webhook) so two
     * near-simultaneous writers for the same organization (e.g. a checkout request racing a
     * webhook delivery) serialize rather than lost-update each other, mirroring {@code
     * OrganizationLlmQuotaRepository#findByOrganizationIdForUpdate}'s identical reasoning.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from OrganizationBilling b where b.organizationId = :organizationId")
    Optional<OrganizationBilling> findByOrganizationIdForUpdate(@Param("organizationId") UUID organizationId);

    /**
     * Used exclusively by {@code BillingService#getOrCreateBilling} -- an atomic Postgres upsert
     * (insert if absent, otherwise a no-op) rather than an application-level check-then-insert.
     * See {@code OrganizationLlmQuotaRepository#upsertPlanLimits}'s Javadoc for why an
     * application-level catch-and-retry cannot safely follow a failed insert under PostgreSQL.
     * {@code DO NOTHING} (not {@code DO UPDATE}) is correct here: whichever caller's insert wins
     * the race, the row it wins with is already exactly the FREE/NONE default this method itself
     * would have inserted, so there is nothing to update.
     *
     * <p>{@code clearAutomatically = true} -- see {@code
     * OrganizationLlmQuotaRepository#upsertPlanLimits}'s Javadoc for why a native query needs this
     * to avoid a stale, already-loaded entity shadowing what it just wrote.
     */
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO organization_billing "
            + "(id, organization_id, plan, subscription_status, cancel_at_period_end, version, created_at, updated_at) "
            + "VALUES (gen_random_uuid(), :organizationId, 'FREE', 'NONE', false, 0, now(), now()) "
            + "ON CONFLICT (organization_id) DO NOTHING",
            nativeQuery = true)
    void insertDefaultIfAbsent(@Param("organizationId") UUID organizationId);
}
