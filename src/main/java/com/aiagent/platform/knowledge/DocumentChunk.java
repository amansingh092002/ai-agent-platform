package com.aiagent.platform.knowledge;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One immutable, ordered piece of a {@link KnowledgeDocument}'s extracted text -- append-only
 * (only {@code created_at}, no {@code updated_at}), matching {@code ConversationMessage}/{@code
 * LlmUsageRecord}. {@link #knowledgeBaseId} and {@link #organizationId} are denormalized from
 * the parent document for the exact same reason {@code Conversation.organizationId} is: {@link
 * com.aiagent.platform.knowledge.VectorSearchRepository}'s similarity search filters directly on
 * these two columns as part of the query itself, never as an afterward in-memory filter.
 *
 * <p>Deliberately does NOT map the underlying table's {@code embedding vector(1536)} column --
 * Hibernate has no native pgvector type, and {@code ddl-auto=validate} only requires every
 * <em>mapped</em> column to exist, not that every table column be mapped. {@link
 * VectorSearchRepository} is the only component that ever reads or writes that column, via
 * native SQL with a {@code ?::vector} cast. This entity/repository pair covers everything else
 * (content, ordering, source metadata).
 */
@Entity
@Table(name = "document_chunks")
@EntityListeners(AuditingEntityListener.class)
public class DocumentChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @NotNull
    @Column(name = "knowledge_base_id", nullable = false)
    private UUID knowledgeBaseId;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "chunk_index", nullable = false)
    private Integer chunkIndex;

    @NotBlank
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @NotNull
    @Column(name = "token_count", nullable = false)
    private Integer tokenCount;

    /** Populated only for formats with a meaningful page concept (PDF); {@code null} for TXT/Markdown. */
    @Column(name = "page_number")
    private Integer pageNumber;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public void setDocumentId(UUID documentId) {
        this.documentId = documentId;
    }

    public UUID getKnowledgeBaseId() {
        return knowledgeBaseId;
    }

    public void setKnowledgeBaseId(UUID knowledgeBaseId) {
        this.knowledgeBaseId = knowledgeBaseId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public Integer getChunkIndex() {
        return chunkIndex;
    }

    public void setChunkIndex(Integer chunkIndex) {
        this.chunkIndex = chunkIndex;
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

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
