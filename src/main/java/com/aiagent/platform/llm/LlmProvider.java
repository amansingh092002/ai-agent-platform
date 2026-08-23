package com.aiagent.platform.llm;

/**
 * Abstraction every LLM provider integration implements. The application/business layer
 * (see {@code LlmUsageGuard}) depends only on this interface -- never on an OpenAI/Anthropic
 * SDK class directly -- so providers can be added, swapped, or mocked in tests freely.
 */
public interface LlmProvider {

    LlmProviderType getProviderType();

    /**
     * Performs the completion. Implementations MUST NOT throw for normal "no answer" cases --
     * only for genuine failures (network, auth, malformed response), which should surface as
     * {@link LlmProviderException} so callers can record a failed usage record accordingly.
     */
    LlmCompletionResponse complete(LlmCompletionRequest request);
}
