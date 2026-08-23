package com.aiagent.platform.llm;

/** Thrown by an {@link LlmProvider} implementation when the actual provider call fails (network, auth, malformed response, or not-yet-implemented in this phase). */
public class LlmProviderException extends RuntimeException {

    private final LlmProviderType provider;

    public LlmProviderException(LlmProviderType provider, String message) {
        super(message);
        this.provider = provider;
    }

    /** {@code cause} is preserved for server-side logs/stack traces only -- {@code message} must already be safe to log and never itself carry the provider's raw response or any credential; see callers. */
    public LlmProviderException(LlmProviderType provider, String message, Throwable cause) {
        super(message, cause);
        this.provider = provider;
    }

    public LlmProviderType getProvider() {
        return provider;
    }
}
