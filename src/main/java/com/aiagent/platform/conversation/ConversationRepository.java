package com.aiagent.platform.conversation;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    /** Prefer this over plain {@code findById} + an assumed agent check: scoping is enforced by the query itself. */
    Optional<Conversation> findByIdAndAgentId(UUID id, UUID agentId);

    /** Same scoping guarantee, keyed by organization instead of agent -- used by the dashboard conversation-detail endpoint. */
    Optional<Conversation> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Phase Q1: Customer 360 timeline's CONVERSATION activity source + {@code ConditionContextBuilder}'s "most recent conversation" lookups. */
    List<Conversation> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(UUID organizationId, UUID customerId);

    /** DB-side count for dashboard summaries -- never loads the underlying rows. */
    long countByOrganizationId(UUID organizationId);

    long countByAgentId(UUID agentId);

    long countByAgentIdAndStatus(UUID agentId, ConversationStatus status);

    /**
     * WhatsApp (and any future non-WEB channel)'s find-or-create-conversation-by-identity lookup
     * -- {@code visitorId} is the channel-derived stable identity (e.g. {@code "whatsapp:" +
     * normalizedPhone}, see {@code WhatsAppChatService}), never a raw value from message content.
     * Not a unique lookup at the DB level (see the V22 migration's index comment), so the most
     * recently created match is used if more than one somehow exists.
     */
    Optional<Conversation> findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(
            UUID agentId, ConversationChannel channel, String visitorId);

    /**
     * Dashboard conversation listing: every filter is optional (the {@code :param is null or ...}
     * pattern lets a single query serve every filter combination instead of a query method per
     * combination), always organization-scoped, and always paginated -- never loads a whole
     * organization's conversation history into memory. {@code from}/{@code to} are wrapped in an
     * explicit {@code cast(... as timestamp)} on their {@code is null} check -- without it,
     * PostgreSQL cannot infer that bind parameter's type from an {@code IS NULL} check alone
     * (see the identical fix/reasoning on {@code LlmUsageRecordRepository#aggregate}).
     */
    @Query("select c from Conversation c where c.organizationId = :organizationId "
            + "and (:agentId is null or c.agentId = :agentId) "
            + "and (:status is null or c.status = :status) "
            + "and (cast(:from as timestamp) is null or c.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or c.createdAt <= :to) "
            + "order by c.createdAt desc")
    Page<Conversation> search(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("status") ConversationStatus status,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            Pageable pageable);

    /** Phase O's "total conversations" core metric -- every filter optional, same idiom as {@link #search}. */
    @Query("select count(c) from Conversation c where c.organizationId = :organizationId "
            + "and (:agentId is null or c.agentId = :agentId) "
            + "and (:channel is null or c.channel = :channel) "
            + "and (cast(:from as timestamp) is null or c.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or c.createdAt <= :to)")
    long countFiltered(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("channel") ConversationChannel channel,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    /** Phase O's Channel Performance breakdown -- conversation counts grouped by channel. */
    @Query("select c.channel as channel, count(c) as count from Conversation c where c.organizationId = :organizationId "
            + "and (:agentId is null or c.agentId = :agentId) "
            + "and (cast(:from as timestamp) is null or c.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or c.createdAt <= :to) "
            + "group by c.channel")
    List<ConversationChannelCountProjection> countByChannel(
            @Param("organizationId") UUID organizationId,
            @Param("agentId") UUID agentId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    /** Phase O's Agent Performance breakdown -- conversation counts grouped by agent. */
    @Query("select c.agentId as agentId, count(c) as count from Conversation c where c.organizationId = :organizationId "
            + "and (:channel is null or c.channel = :channel) "
            + "and (cast(:from as timestamp) is null or c.createdAt >= :from) "
            + "and (cast(:to as timestamp) is null or c.createdAt <= :to) "
            + "group by c.agentId")
    List<ConversationAgentCountProjection> countByAgent(
            @Param("organizationId") UUID organizationId,
            @Param("channel") ConversationChannel channel,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
