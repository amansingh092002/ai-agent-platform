package com.aiagent.platform.llm;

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
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * An append-only record of one completion attempt's token usage. Deliberately does NOT store
 * conversation content -- only counts and identifiers -- so it stays safe to retain
 * indefinitely for billing/reporting. Has no {@code updated_at} (only {@code created_at}), so
 * this does not extend {@code BaseAuditableEntity}, matching {@code AuditLog}/{@code
 * RefreshToken}.
 *
 * <p>{@link #organizationId}/{@link #agentId} are nullable at the database level (their FKs
 * use {@code ON DELETE SET NULL}, mirroring {@code AuditLog}) so usage history survives even a
 * hard deletion of the organization/agent that generated it -- but the application always
 * populates both when a new record is created; see the {@code @NotNull} below.
 */
@Entity
@Table(name = "llm_usage_records")
@EntityListeners(AuditingEntityListener.class)
public class LlmUsageRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id")
    private UUID organizationId;

    @NotNull
    @Column(name = "agent_id")
    private UUID agentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private LlmProviderType provider;

    @NotBlank
    @Size(max = 100)
    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @NotNull
    @Column(name = "input_tokens", nullable = false)
    private Integer inputTokens;

    @NotNull
    @Column(name = "output_tokens", nullable = false)
    private Integer outputTokens;

    @NotNull
    @Column(name = "total_tokens", nullable = false)
    private Integer totalTokens;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private UsageRequestStatus status;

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

    public LlmProviderType getProvider() {
        return provider;
    }

    public void setProvider(LlmProviderType provider) {
        this.provider = provider;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getInputTokens() {
        return inputTokens;
    }

    public void setInputTokens(Integer inputTokens) {
        this.inputTokens = inputTokens;
    }

    public Integer getOutputTokens() {
        return outputTokens;
    }

    public void setOutputTokens(Integer outputTokens) {
        this.outputTokens = outputTokens;
    }

    public Integer getTotalTokens() {
        return totalTokens;
    }

    public void setTotalTokens(Integer totalTokens) {
        this.totalTokens = totalTokens;
    }

    public UsageRequestStatus getStatus() {
        return status;
    }

    public void setStatus(UsageRequestStatus status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
