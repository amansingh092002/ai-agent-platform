package com.aiagent.platform.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One immutable turn in a {@link Conversation}. Append-only (only {@code created_at}, no
 * {@code updated_at}), matching {@code AuditLog}/{@code LlmUsageRecord}.
 *
 * <p>{@link #sequenceNumber} is a database-generated, globally monotonic tiebreaker (same
 * technique as {@code User.numericId}): two messages from the same turn can be persisted
 * within the same millisecond, so {@code created_at} alone is not a reliable deterministic
 * ordering key. All "messages in order" queries order by this column, not {@code created_at}.
 *
 * <p>{@link #tokenCount} is populated only for ASSISTANT messages (the provider's reported
 * output token count for that turn) -- providers do not report a meaningful per-message token
 * cost for individual historical USER messages.
 */
@Entity
@Table(name = "conversation_messages")
@EntityListeners(AuditingEntityListener.class)
public class ConversationMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private ConversationMessageRole role;

    @NotBlank
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "token_count")
    private Integer tokenCount;

    @Generated(event = EventType.INSERT)
    @Column(name = "sequence_number", insertable = false, updatable = false, nullable = false, unique = true)
    private Long sequenceNumber;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public ConversationMessageRole getRole() {
        return role;
    }

    public void setRole(ConversationMessageRole role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Integer getTokenCount() {
        return tokenCount;
    }

    public void setTokenCount(Integer tokenCount) {
        this.tokenCount = tokenCount;
    }

    public Long getSequenceNumber() {
        return sequenceNumber;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
