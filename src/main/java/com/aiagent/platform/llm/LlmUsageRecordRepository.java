package com.aiagent.platform.llm;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LlmUsageRecordRepository extends JpaRepository<LlmUsageRecord, UUID> {

    /** Usage by organization. */
    List<LlmUsageRecord> findByOrganizationId(UUID organizationId);

    /** Usage by agent. */
    List<LlmUsageRecord> findByAgentId(UUID agentId);

    /** Usage by provider/model. */
    List<LlmUsageRecord> findByProviderAndModel(LlmProviderType provider, String model);

    /**
     * Request count since a point in time (inclusive of both SUCCESS and FAILURE records --
     * a failed attempt still consumed a request slot). Used for both the current-monthly and
     * current-daily checks by passing the start of the relevant window as {@code since}.
     */
    long countByOrganizationIdAndCreatedAtGreaterThanEqual(UUID organizationId, LocalDateTime since);

    /** Cumulative token usage since a point in time. Used for the current-monthly token check by passing the start of the month as {@code since}. */
    @Query("select coalesce(sum(r.totalTokens), 0) from LlmUsageRecord r "
            + "where r.organizationId = :organizationId and r.createdAt >= :since")
    long sumTotalTokensByOrganizationIdSince(@Param("organizationId") UUID organizationId, @Param("since") LocalDateTime since);

    /** Input-token-only breakdown for the billing usage response -- see {@code BillingService#getUsage}; enforcement itself still uses the single combined {@link #sumTotalTokensByOrganizationIdSince} above. */
    @Query("select coalesce(sum(r.inputTokens), 0) from LlmUsageRecord r "
            + "where r.organizationId = :organizationId and r.createdAt >= :since")
    long sumInputTokensByOrganizationIdSince(@Param("organizationId") UUID organizationId, @Param("since") LocalDateTime since);

    /** Output-token-only breakdown for the billing usage response -- see {@code BillingService#getUsage}. */
    @Query("select coalesce(sum(r.outputTokens), 0) from LlmUsageRecord r "
            + "where r.organizationId = :organizationId and r.createdAt >= :since")
    long sumOutputTokensByOrganizationIdSince(@Param("organizationId") UUID organizationId, @Param("since") LocalDateTime since);

    /** Cumulative token usage for one agent (all time) -- used by the agent-stats dashboard endpoint. */
    @Query("select coalesce(sum(r.totalTokens), 0) from LlmUsageRecord r where r.agentId = :agentId")
    long sumTotalTokensByAgentId(@Param("agentId") UUID agentId);

    long countByAgentIdAndStatus(UUID agentId, UsageRequestStatus status);

    /**
     * Every usage-dashboard filter (agentId/provider/model/date-range) is optional -- the
     * {@code :param is null or ...} pattern serves every combination with one query rather than
     * one query method per combination. All six aggregates are computed by a single DB-side
     * pass over the matching rows; no row is ever loaded into application memory just to be
     * summed or counted. {@code successStatus}/{@code failureStatus} are passed in as bound
     * parameters (rather than inlined as JPQL enum literals) to avoid any ambiguity in how the
     * JPA provider parses bare enum literals in HQL/JPQL. {@code from}/{@code to} are wrapped in
     * an explicit {@code cast(... as timestamp)} on their {@code is null} check specifically --
     * without it, PostgreSQL cannot infer a bind parameter's type from an {@code IS NULL} check
     * alone (it errors with "could not determine data type of parameter"), even though the same
     * named parameter is used with an inferable type later in the same query.
     */
    @Query("select "
            + "count(r) as totalRequests, "
            + "coalesce(sum(case when r.status = :successStatus then 1L else 0L end), 0L) as successfulRequests, "
            + "coalesce(sum(case when r.status = :failureStatus then 1L else 0L end), 0L) as failedRequests, "
            + "coalesce(sum(r.inputTokens), 0L) as totalInputTokens, "
            + "coalesce(sum(r.outputTokens), 0L) as totalOutputTokens, "
            + "coalesce(sum(r.totalTokens), 0L) as totalTokens "
            + "from LlmUsageRecord r "
            + "where r.organizationId = :organizationId "
            + "and (cast(:from as timestamp) is null or r.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or r.createdAt <= :to) "
            + "and (:agentId is null or r.agentId = :agentId) "
            + "and (:provider is null or r.provider = :provider) "
            + "and (:model is null or r.model = :model)")
    UsageAggregateProjection aggregate(
            @Param("organizationId") UUID organizationId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("agentId") UUID agentId,
            @Param("provider") LlmProviderType provider,
            @Param("model") String model,
            @Param("successStatus") UsageRequestStatus successStatus,
            @Param("failureStatus") UsageRequestStatus failureStatus);

    /** Same filter set as {@link #aggregate}, grouped by agent. */
    @Query("select r.agentId as agentId, count(r) as totalRequests, coalesce(sum(r.totalTokens), 0L) as totalTokens "
            + "from LlmUsageRecord r "
            + "where r.organizationId = :organizationId "
            + "and (cast(:from as timestamp) is null or r.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or r.createdAt <= :to) "
            + "and (:agentId is null or r.agentId = :agentId) "
            + "and (:provider is null or r.provider = :provider) "
            + "and (:model is null or r.model = :model) "
            + "group by r.agentId")
    List<UsageByAgentProjection> aggregateByAgent(
            @Param("organizationId") UUID organizationId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("agentId") UUID agentId,
            @Param("provider") LlmProviderType provider,
            @Param("model") String model);

    /** Same filter set as {@link #aggregate}, grouped by provider/model. */
    @Query("select r.provider as provider, r.model as model, count(r) as totalRequests, "
            + "coalesce(sum(r.totalTokens), 0L) as totalTokens "
            + "from LlmUsageRecord r "
            + "where r.organizationId = :organizationId "
            + "and (cast(:from as timestamp) is null or r.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or r.createdAt <= :to) "
            + "and (:agentId is null or r.agentId = :agentId) "
            + "and (:provider is null or r.provider = :provider) "
            + "and (:model is null or r.model = :model) "
            + "group by r.provider, r.model")
    List<UsageByProviderModelProjection> aggregateByProviderModel(
            @Param("organizationId") UUID organizationId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("agentId") UUID agentId,
            @Param("provider") LlmProviderType provider,
            @Param("model") String model);

    /**
     * Phase O's "AI cost" analytics -- grouped by provider/model with SEPARATE input/output token
     * sums (unlike {@link #aggregateByProviderModel}'s combined {@code totalTokens}), because
     * {@code LlmPricingService#estimateCostUsd} needs both separately. Returns one row per
     * distinct provider/model actually used in range (typically a handful), never one row per
     * raw usage record -- {@code OutcomeAnalyticsService} calls the pricing service once per
     * returned row, never once per record.
     */
    @Query("select r.provider as provider, r.model as model, "
            + "coalesce(sum(r.inputTokens), 0L) as sumInputTokens, coalesce(sum(r.outputTokens), 0L) as sumOutputTokens "
            + "from LlmUsageRecord r "
            + "where r.organizationId = :organizationId "
            + "and (cast(:from as timestamp) is null or r.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or r.createdAt <= :to) "
            + "and (:agentId is null or r.agentId = :agentId) "
            + "group by r.provider, r.model")
    List<UsageCostInputsByProviderModelProjection> aggregateCostInputsByProviderModel(
            @Param("organizationId") UUID organizationId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("agentId") UUID agentId);

    /** Same filter set as {@link #aggregate}, returning the matching raw records -- always paginated, never the full result set. */
    @Query("select r from LlmUsageRecord r "
            + "where r.organizationId = :organizationId "
            + "and (cast(:from as timestamp) is null or r.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or r.createdAt <= :to) "
            + "and (:agentId is null or r.agentId = :agentId) "
            + "and (:provider is null or r.provider = :provider) "
            + "and (:model is null or r.model = :model) "
            + "order by r.createdAt desc")
    Page<LlmUsageRecord> search(
            @Param("organizationId") UUID organizationId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("agentId") UUID agentId,
            @Param("provider") LlmProviderType provider,
            @Param("model") String model,
            Pageable pageable);
}
