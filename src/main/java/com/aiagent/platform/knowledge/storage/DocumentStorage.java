package com.aiagent.platform.knowledge.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * Abstraction over where an uploaded document's raw bytes physically live. The only
 * implementation in this phase is {@link LocalDocumentStorage} (local filesystem, acceptable for
 * a first version per this phase's spec); a future production object-storage backend (S3, GCS,
 * Azure Blob) implements this same interface without any change to {@code
 * KnowledgeDocumentService} or the document processing pipeline, which depend only on this
 * contract.
 *
 * <p>Every method is keyed by a server-generated {@code storageKey} (see {@link
 * #store}'s return value) -- never by the client-supplied original filename, which is
 * display-only (see {@code KnowledgeDocument#getOriginalFilename()}) and is never interpreted as
 * a path by any implementation.
 */
public interface DocumentStorage {

    /**
     * Persists {@code content} and returns the opaque key future calls must use to retrieve or
     * delete it. Implementations must derive the physical location entirely from {@code
     * knowledgeBaseId}/{@code documentId} (both server-generated UUIDs) -- never from any
     * client-supplied value -- so path traversal is structurally impossible, not merely
     * validated against.
     */
    String store(UUID knowledgeBaseId, UUID documentId, InputStream content) throws IOException;

    InputStream retrieve(String storageKey) throws IOException;

    void delete(String storageKey);
}
