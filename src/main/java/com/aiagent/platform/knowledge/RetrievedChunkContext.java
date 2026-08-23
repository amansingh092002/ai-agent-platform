package com.aiagent.platform.knowledge;

/** One retrieved chunk's content paired with where it came from. */
public record RetrievedChunkContext(String content, RetrievedSource source) {
}
