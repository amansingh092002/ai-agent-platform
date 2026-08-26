package com.aiagent.platform.analytics;

import com.aiagent.platform.conversation.ConversationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * An immutable, analytics-facing record of ONE trusted business-domain transition (see
 * {@link OutcomeType}'s Javadoc). Append-only -- like {@link com.aiagent.platform.audit.AuditLog},
 * this does not extend {@code BaseAuditableEntity} since there is no {@code updated_at} to track.
 *
 * <p><strong>Never a second source of truth</strong> (see the phase's own explicit rule): {@link
 * #sourceType}/{@link #sourceId} point back at the authoritative row (a {@code Lead}, an {@code
 * Appointment}, a {@code VoiceSession}, or a {@code Conversation}) that this event was derived
 * from; this row itself carries only what is needed to aggregate business outcomes, never a copy
 * of that row's own business data (name, email, transcript, etc. -- see {@link #metadataJson}'s
 * Javadoc on why it stays small and non-PII).
 *
 * <p>{@link #organizationId}/{@link #agentId}/{@link #conversationId}/{@link #channel} are plain
 * scalar columns (no {@code @ManyToOne}), matching every other tenant-scoped entity in this
 * codebase (e.g. {@code Lead}, {@code Appointment}, {@code Conversation}).
 */
@Entity
@Table(name = "outcome_events")
@EntityListeners(AuditingEntityListener.class)
public class OutcomeEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @Column(name = "conversation_id")
    private UUID conversationId;

    /** {@code null} only when the conversation this outcome originated from could not be resolved (e.g. it was deleted) -- see {@code OutcomeEventService}'s "unknown, never guessed" resolution rule. */
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 30)
    private ConversationChannel channel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_type", nullable = false, length = 40)
    private OutcomeType outcomeType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_status", nullable = false, length = 20)
    private OutcomeStatus outcomeStatus;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 40)
    private OutcomeSourceType sourceType;

    @NotNull
    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @NotNull
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    /** Small, safe, structured context only (e.g. {@code {"previousStatus":"NEW"}}) -- never a phone number, email, transcript, or other PII (see the phase's own privacy requirement). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private String metadataJson;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public ConversationChannel getChannel() {
        return channel;
    }

    public void setChannel(ConversationChannel channel) {
        this.channel = channel;
    }

    public OutcomeType getOutcomeType() {
        return outcomeType;
    }

    public void setOutcomeType(OutcomeType outcomeType) {
        this.outcomeType = outcomeType;
    }

    public OutcomeStatus getOutcomeStatus() {
        return outcomeStatus;
    }

    public void setOutcomeStatus(OutcomeStatus outcomeStatus) {
        this.outcomeStatus = outcomeStatus;
    }

    public OutcomeSourceType getSourceType() {
        return sourceType;
    }

    public void setSourceType(OutcomeSourceType sourceType) {
        this.sourceType = sourceType;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public void setMetadataJson(String metadataJson) {
        this.metadataJson = metadataJson;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
