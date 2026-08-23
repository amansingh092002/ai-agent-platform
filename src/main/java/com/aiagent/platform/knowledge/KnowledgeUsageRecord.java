package com.aiagent.platform.knowledge;

import com.aiagent.platform.llm.UsageRequestStatus;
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
 * An append-only record of one embedding call's token usage -- the embedding-side equivalent of
 * {@code LlmUsageRecord}, deliberately kept in its own table rather than mixed into it (see the
 * V14 migration's comment): embeddings are a different resource with a different cost shape and
 * are not gated by {@code organization_llm_quotas}. Exists for cost visibility/audit in this
 * phase; reuses {@link UsageRequestStatus} (SUCCESS/FAILURE/PENDING) since "outcome of one usage
 * attempt" is the same concept regardless of which kind of provider call it was.
 */
@Entity
@Table(name = "knowledge_usage_records")
@EntityListeners(AuditingEntityListener.class)
public class KnowledgeUsageRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "knowledge_base_id")
    private UUID knowledgeBaseId;

    @Column(name = "document_id")
    private UUID documentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "usage_type", nullable = false, length = 30)
    private KnowledgeUsageType usageType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private EmbeddingProviderType provider;

    @NotBlank
    @Size(max = 100)
    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @NotNull
    @Column(name = "token_count", nullable = false)
    private Integer tokenCount;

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

    public UUID getKnowledgeBaseId() {
        return knowledgeBaseId;
    }

    public void setKnowledgeBaseId(UUID knowledgeBaseId) {
        this.knowledgeBaseId = knowledgeBaseId;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public void setDocumentId(UUID documentId) {
        this.documentId = documentId;
    }

    public KnowledgeUsageType getUsageType() {
        return usageType;
    }

    public void setUsageType(KnowledgeUsageType usageType) {
        this.usageType = usageType;
    }

    public EmbeddingProviderType getProvider() {
        return provider;
    }

    public void setProvider(EmbeddingProviderType provider) {
        this.provider = provider;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getTokenCount() {
        return tokenCount;
    }

    public void setTokenCount(Integer tokenCount) {
        this.tokenCount = tokenCount;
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
