package com.aiagent.platform.voice;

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
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One completed call's telephony usage -- tracked entirely SEPARATELY from {@code
 * LlmUsageRecord} (see the phase's explicit "do not mix telephony minutes with LLM token usage"
 * requirement). Append-only: never updated after creation, exactly one row per {@link
 * VoiceSession}. LLM calls placed during the same voice session are still independently recorded
 * by the existing, unmodified {@code LlmUsageGuard}/{@code LlmUsageRecord} -- this table exists
 * purely so a future voice-minutes billing model has a clean, independent source to sum, without
 * incorrectly conflating a phone call's duration with a token count.
 */
@Entity
@Table(name = "voice_usage_records")
@EntityListeners(AuditingEntityListener.class)
public class VoiceUsageRecord {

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

    @NotNull
    @Column(name = "voice_session_id", nullable = false)
    private UUID voiceSessionId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 20)
    private CallDirection direction;

    @NotNull
    @Column(name = "duration_seconds", nullable = false)
    private Integer durationSeconds;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private VoiceProviderType provider;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private VoiceSessionStatus status;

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

    public UUID getVoiceSessionId() {
        return voiceSessionId;
    }

    public void setVoiceSessionId(UUID voiceSessionId) {
        this.voiceSessionId = voiceSessionId;
    }

    public CallDirection getDirection() {
        return direction;
    }

    public void setDirection(CallDirection direction) {
        this.direction = direction;
    }

    public Integer getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(Integer durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public VoiceProviderType getProvider() {
        return provider;
    }

    public void setProvider(VoiceProviderType provider) {
        this.provider = provider;
    }

    public VoiceSessionStatus getStatus() {
        return status;
    }

    public void setStatus(VoiceSessionStatus status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
