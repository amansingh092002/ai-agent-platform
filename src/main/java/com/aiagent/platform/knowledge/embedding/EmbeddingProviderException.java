package com.aiagent.platform.knowledge.embedding;

import com.aiagent.platform.knowledge.EmbeddingProviderType;

/** Thrown by an {@link EmbeddingProvider} for any genuine failure (network, auth, malformed response, missing configuration) -- never for an ordinary "no embedding needed" case, which does not exist for this interface. */
public class EmbeddingProviderException extends RuntimeException {

    public EmbeddingProviderException(EmbeddingProviderType provider, String message) {
        super("[" + provider + "] " + message);
    }

    public EmbeddingProviderException(EmbeddingProviderType provider, String message, Throwable cause) {
        super("[" + provider + "] " + message, cause);
    }
}
