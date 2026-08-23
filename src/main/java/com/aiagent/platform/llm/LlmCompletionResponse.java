package com.aiagent.platform.llm;

import java.util.List;
import java.util.Map;

/**
 * Normalized completion result, identical in shape regardless of which provider produced it.
 * {@link #toolCalls}, when non-empty, means the model wants one or more tools invoked before it
 * can produce a final answer -- {@link #text} may still carry accompanying preamble text in that
 * case (both providers allow it), so callers must check {@link #hasToolCalls()} first, never
 * infer "final answer" from {@code text} being non-blank. The 7-arg constructor preserves every
 * pre-existing caller's exact behavior (empty tool calls -- a plain text response).
 */
public record LlmCompletionResponse(
        String text,
        LlmProviderType provider,
        String model,
        int inputTokens,
        int outputTokens,
        int totalTokens,
        Map<String, String> metadata,
        List<ToolCall> toolCalls) {

    public LlmCompletionResponse(
            String text,
            LlmProviderType provider,
            String model,
            int inputTokens,
            int outputTokens,
            int totalTokens,
            Map<String, String> metadata) {
        this(text, provider, model, inputTokens, outputTokens, totalTokens, metadata, List.of());
    }

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
