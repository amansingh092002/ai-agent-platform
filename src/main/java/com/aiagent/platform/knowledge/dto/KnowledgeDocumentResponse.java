package com.aiagent.platform.knowledge.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Never carries {@code storageKey} (an internal filesystem/object-storage handle) -- see {@code KnowledgeDocument}'s Javadoc for why that must never reach a client. */
public record KnowledgeDocumentResponse(
        UUID id,
        UUID knowledgeBaseId,
        String originalFilename,
        String contentType,
        Long fileSize,
        String status,
        String processingError,
        Integer chunkCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
