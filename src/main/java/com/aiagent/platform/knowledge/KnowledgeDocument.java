package com.aiagent.platform.knowledge;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Metadata for one uploaded file within a {@link KnowledgeBase}. {@link #originalFilename} is
 * the client-supplied name -- display-only, never trusted as a filesystem path or interpreted in
 * any way (see {@code LocalDocumentStorage}); {@link #storageKey} is the actual, server-generated
 * handle used to read/write the underlying file content via {@code DocumentStorage}.
 *
 * <p>{@link #checksum} (SHA-256 of the raw uploaded bytes) is what duplicate-upload detection is
 * keyed on, scoped per knowledge base -- see {@code KnowledgeDocumentService}: re-uploading
 * identical content is rejected before any text extraction or embedding call happens.
 *
 * <p>{@link #processingError}, when {@link #status} is {@code FAILED}, is always a short, safe,
 * human-readable summary -- never a raw exception message or stack trace.
 */
@Entity
@Table(name = "knowledge_documents")
public class KnowledgeDocument extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "knowledge_base_id", nullable = false)
    private UUID knowledgeBaseId;

    @NotBlank
    @Size(max = 255)
    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @NotBlank
    @Size(max = 100)
    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @NotNull
    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @NotBlank
    @Size(max = 500)
    @Column(name = "storage_key", nullable = false, length = 500)
    private String storageKey;

    @NotBlank
    @Size(max = 64)
    @Column(name = "checksum", nullable = false, length = 64)
    private String checksum;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private KnowledgeDocumentStatus status;

    @Size(max = 1000)
    @Column(name = "processing_error", length = 1000)
    private String processingError;

    @NotNull
    @Column(name = "chunk_count", nullable = false)
    private Integer chunkCount = 0;

    public UUID getId() {
        return id;
    }

    public UUID getKnowledgeBaseId() {
        return knowledgeBaseId;
    }

    public void setKnowledgeBaseId(UUID knowledgeBaseId) {
        this.knowledgeBaseId = knowledgeBaseId;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public void setOriginalFilename(String originalFilename) {
        this.originalFilename = originalFilename;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public String getChecksum() {
        return checksum;
    }

    public void setChecksum(String checksum) {
        this.checksum = checksum;
    }

    public KnowledgeDocumentStatus getStatus() {
        return status;
    }

    public void setStatus(KnowledgeDocumentStatus status) {
        this.status = status;
    }

    public String getProcessingError() {
        return processingError;
    }

    public void setProcessingError(String processingError) {
        this.processingError = processingError;
    }

    public Integer getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(Integer chunkCount) {
        this.chunkCount = chunkCount;
    }
}
