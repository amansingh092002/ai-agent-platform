package com.aiagent.platform.analytics;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutcomeEventRepository extends JpaRepository<OutcomeEvent, UUID> {

    /**
     * A genuine, atomic Postgres {@code INSERT ... ON CONFLICT DO NOTHING} keyed on {@code
     * uq_outcome_events_org_type_source} -- never a Java-level "check then insert" (see {@code
     * DoNotCallEntryRepository#insertIfAbsent}'s identical reasoning: Postgres aborts the whole
     * transaction on the first failed statement, so a check-then-act race would be unsafe here).
     * Recording the SAME trusted domain transition twice (a retried request, a duplicate webhook
     * delivery) is a silent no-op, never a duplicate row and never a thrown exception.
     */
    @Modifying
    @Query(value = "INSERT INTO outcome_events "
            + "(id, organization_id, agent_id, conversation_id, channel, outcome_type, outcome_status, source_type, source_id, occurred_at, metadata, created_at) "
            + "VALUES (gen_random_uuid(), :organizationId, :agentId, :conversationId, :channel, :outcomeType, :outcomeStatus, :sourceType, :sourceId, :occurredAt, CAST(:metadataJson AS JSONB), now()) "
            + "ON CONFLICT (organization_id, outcome_type, source_type, source_id) DO NOTHING",
            nativeQuery = true)
    void insertIfAbsent(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("conversationId") UUID conversationId,
            @Param("channel") String channel,
            @Param("outcomeType") String outcomeType,
            @Param("outcomeStatus") String outcomeStatus,
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId,
            @Param("occurredAt") Instant occurredAt,
            @Param("metadataJson") String metadataJson);

    /**
     * Every filter is optional -- the {@code :param is null or ...} pattern serves the whole
     * "core metrics" / "funnel" surface with one query, mirroring {@code
     * LlmUsageRecordRepository#aggregate}'s identical idiom. Grouped by {@code outcomeType} so a
     * single call returns every outcome count needed for the funnel/core-metrics response.
     */
    @Query("select o.outcomeType as outcomeType, count(o) as count from OutcomeEvent o "
            + "where o.organizationId = :organizationId "
            + "and (:agentId is null or o.agentId = :agentId) "
            + "and (:channel is null or o.channel = :channel) "
            + "and o.outcomeStatus = :outcomeStatus "
            + "and (cast(:from as timestamp) is null or o.occurredAt >= :from) "
            + "and (cast(:to as timestamp) is null or o.occurredAt <= :to) "
            + "group by o.outcomeType")
    List<OutcomeCountProjection> countByOutcomeType(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("channel") com.aiagent.platform.conversation.ConversationChannel channel,
            @Param("outcomeStatus") OutcomeStatus outcomeStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    /** Same filter set as {@link #countByOutcomeType}, grouped additionally by channel -- section 16's Channel Performance breakdown. */
    @Query("select o.channel as channel, o.outcomeType as outcomeType, count(o) as count from OutcomeEvent o "
            + "where o.organizationId = :organizationId "
            + "and (:agentId is null or o.agentId = :agentId) "
            + "and o.outcomeStatus = :outcomeStatus "
            + "and (cast(:from as timestamp) is null or o.occurredAt >= :from) "
            + "and (cast(:to as timestamp) is null or o.occurredAt <= :to) "
            + "group by o.channel, o.outcomeType")
    List<OutcomeByChannelProjection> countByOutcomeTypeAndChannel(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("outcomeStatus") OutcomeStatus outcomeStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    /** Same filter set as {@link #countByOutcomeType}, grouped additionally by agent -- section 15's Agent Performance comparison. */
    @Query("select o.agentId as agentId, o.outcomeType as outcomeType, count(o) as count from OutcomeEvent o "
            + "where o.organizationId = :organizationId "
            + "and (:channel is null or o.channel = :channel) "
            + "and o.outcomeStatus = :outcomeStatus "
            + "and (cast(:from as timestamp) is null or o.occurredAt >= :from) "
            + "and (cast(:to as timestamp) is null or o.occurredAt <= :to) "
            + "group by o.agentId, o.outcomeType")
    List<OutcomeByAgentProjection> countByOutcomeTypeAndAgent(
            @Param("organizationId") UUID organizationId,
            @Param("channel") com.aiagent.platform.conversation.ConversationChannel channel,
            @Param("outcomeStatus") OutcomeStatus outcomeStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    /** Drill-down: the matching raw events, always paginated, never the full result set (see section 26). */
    @Query("select o from OutcomeEvent o where o.organizationId = :organizationId "
            + "and (:agentId is null or o.agentId = :agentId) "
            + "and (:channel is null or o.channel = :channel) "
            + "and (:outcomeType is null or o.outcomeType = :outcomeType) "
            + "and (:outcomeStatus is null or o.outcomeStatus = :outcomeStatus) "
            + "and (cast(:from as timestamp) is null or o.occurredAt >= :from) "
            + "and (cast(:to as timestamp) is null or o.occurredAt <= :to) "
            + "order by o.occurredAt desc")
    Page<OutcomeEvent> search(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("channel") com.aiagent.platform.conversation.ConversationChannel channel,
            @Param("outcomeType") OutcomeType outcomeType,
            @Param("outcomeStatus") OutcomeStatus outcomeStatus,
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable);

    /** Distinct customers/subjects for a given outcome type -- used for "unique customers/subjects where safely derivable" (section 10); derived from distinct source ids of LEAD-sourced events, never a guess. */
    @Query("select count(distinct o.sourceId) from OutcomeEvent o where o.organizationId = :organizationId "
            + "and o.outcomeType = :outcomeType and o.outcomeStatus = :outcomeStatus "
            + "and (cast(:from as timestamp) is null or o.occurredAt >= :from) "
            + "and (cast(:to as timestamp) is null or o.occurredAt <= :to)")
    long countDistinctSourceByOutcomeType(
            @Param("organizationId") UUID organizationId,
            @Param("outcomeType") OutcomeType outcomeType,
            @Param("outcomeStatus") OutcomeStatus outcomeStatus,
            @Param("from") Instant from,
            @Param("to") Instant to);

    List<OutcomeEvent> findByOrganizationIdAndOutcomeTypeAndSourceId(UUID organizationId, OutcomeType outcomeType, UUID sourceId);
}
