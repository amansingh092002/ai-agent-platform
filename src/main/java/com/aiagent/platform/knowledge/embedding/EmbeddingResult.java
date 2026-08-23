package com.aiagent.platform.knowledge.embedding;

/** One generated embedding vector plus the token count the provider (or, for the local provider, an estimate) reports it cost. */
public record EmbeddingResult(float[] vector, int tokenCount) {
}
