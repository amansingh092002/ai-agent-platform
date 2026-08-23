package com.aiagent.platform.knowledge;

/**
 * The set of embedding providers this platform can generate vectors with. Deliberately separate
 * from {@code com.aiagent.platform.llm.LlmProviderType} (chat completion providers): the two
 * concepts aren't the same set (Anthropic offers no embeddings API) and conflating them would
 * make {@code Agent.provider} ambiguous between "provider this agent chats through" and
 * "provider its knowledge was embedded with".
 */
public enum EmbeddingProviderType {
    OPENAI,
    /** A real, network-free, deterministic embedding function -- see {@code LocalDeterministicEmbeddingProvider}. Active on every profile except {@code prod}. */
    LOCAL
}
