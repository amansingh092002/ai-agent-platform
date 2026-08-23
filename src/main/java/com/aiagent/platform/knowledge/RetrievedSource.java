package com.aiagent.platform.knowledge;

import java.util.UUID;

/**
 * The safe, minimal citation metadata for one retrieved chunk -- deliberately excludes the raw
 * chunk id and the raw similarity score, neither of which is meaningful outside this backend.
 * {@code documentId} is included because it is already the same kind of platform identifier the
 * dashboard already works with (not organization-private on its own); a future phase that
 * surfaces citations through the public widget API would still want to map this to something
 * even less internal, but that mapping is out of scope for this phase -- see the README's
 * "Remaining limitations" note.
 */
public record RetrievedSource(UUID documentId, String filename, Integer pageNumber) {
}
