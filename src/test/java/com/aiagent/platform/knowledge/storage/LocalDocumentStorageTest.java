package com.aiagent.platform.knowledge.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Security-focused coverage of {@link LocalDocumentStorage}'s path-traversal defense: every
 * storage key this class itself generates is two server-side UUIDs joined by a slash, which
 * cannot contain a traversal sequence -- but {@link #resolveWithinRoot} is defense in depth for
 * any storage key obtained another way (e.g. a corrupted/tampered {@code storage_key} column
 * value), so this test constructs traversal attempts directly against the public API rather than
 * only exercising the happy path.
 */
class LocalDocumentStorageTest {

    @TempDir
    Path tempDir;

    private LocalDocumentStorage newStorage() throws IOException {
        return new LocalDocumentStorage(tempDir.resolve("knowledge-documents").toString());
    }

    @Test
    void storesAndRetrievesContentByteForByteUnderTheConfiguredRoot() throws Exception {
        LocalDocumentStorage storage = newStorage();
        byte[] content = "hello world".getBytes(StandardCharsets.UTF_8);

        String storageKey = storage.store(UUID.randomUUID(), UUID.randomUUID(), new ByteArrayInputStream(content));

        try (InputStream in = storage.retrieve(storageKey)) {
            assertThat(in.readAllBytes()).isEqualTo(content);
        }
    }

    @Test
    void retrieveRejectsAStorageKeyThatAttemptsToEscapeTheRootDirectory() throws Exception {
        LocalDocumentStorage storage = newStorage();

        assertThatThrownBy(() -> storage.retrieve("../../../../etc/passwd")).isInstanceOf(IOException.class);
    }

    @Test
    void deleteWithATraversalStorageKeyNeverTouchesAnythingOutsideTheRootAndDoesNotThrow() throws Exception {
        LocalDocumentStorage storage = newStorage();

        Path sentinel = tempDir.resolve("sentinel.txt");
        Files.writeString(sentinel, "must survive");

        // delete() is documented as best-effort (never throws) -- a malicious/corrupted storage
        // key must be silently rejected internally, never allowed to delete a file outside root.
        storage.delete("../sentinel.txt");

        assertThat(Files.readString(sentinel)).isEqualTo("must survive");
    }

    @Test
    void aStorageKeyWithNoTraversalButAnAbsolutePathIsAlsoRejected() throws Exception {
        LocalDocumentStorage storage = newStorage();

        assertThatThrownBy(() -> storage.retrieve("/etc/passwd")).isInstanceOf(IOException.class);
    }
}
