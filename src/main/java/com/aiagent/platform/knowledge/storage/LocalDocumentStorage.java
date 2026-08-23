package com.aiagent.platform.knowledge.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Local-filesystem {@link DocumentStorage}, acceptable for a first version per this phase's
 * spec -- see that interface's Javadoc for how a production object-storage backend would replace
 * this later without touching any caller. Every storage key is exactly {@code
 * "{knowledgeBaseId}/{documentId}"}, both server-generated UUIDs -- the client-supplied original
 * filename never appears in any path this class constructs, and {@link #resolveWithinRoot}
 * additionally verifies, on every operation, that the resolved path never escapes the configured
 * root directory, regardless of how {@code storageKey} was obtained.
 */
@Component
public class LocalDocumentStorage implements DocumentStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalDocumentStorage.class);

    private final Path rootDirectory;

    public LocalDocumentStorage(@Value("${app.knowledge.storage.local.root-directory}") String rootDirectory)
            throws IOException {
        this.rootDirectory = Paths.get(rootDirectory).toAbsolutePath().normalize();
        Files.createDirectories(this.rootDirectory);
    }

    @Override
    public String store(UUID knowledgeBaseId, UUID documentId, InputStream content) throws IOException {
        String storageKey = knowledgeBaseId + "/" + documentId;
        Path target = resolveWithinRoot(storageKey);
        Files.createDirectories(target.getParent());
        Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        return storageKey;
    }

    @Override
    public InputStream retrieve(String storageKey) throws IOException {
        return Files.newInputStream(resolveWithinRoot(storageKey));
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolveWithinRoot(storageKey));
        } catch (IOException ex) {
            // Best-effort: an already-missing or transiently-locked file must not fail the
            // caller's overall delete flow (e.g. deleting the KnowledgeDocument row itself).
            log.warn("Failed to delete local document storage file for key {}: {}", storageKey, ex.getMessage());
        }
    }

    /**
     * Resolves {@code storageKey} against the root directory and rejects anything that would
     * escape it (e.g. a {@code storageKey} containing {@code ../}) -- defense in depth on top of
     * every {@code storageKey} this class itself generates already being two UUIDs joined by a
     * slash, which cannot contain path traversal sequences in the first place.
     */
    private Path resolveWithinRoot(String storageKey) throws IOException {
        Path resolved = rootDirectory.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootDirectory)) {
            throw new IOException("Resolved storage path escapes the configured root directory");
        }
        return resolved;
    }
}
