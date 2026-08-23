package com.aiagent.platform.llm;

import java.util.List;

/**
 * Provider-agnostic completion request. The application/business layer builds this from an
 * {@code Agent}'s configuration and never touches a provider SDK type directly. {@link #tools},
 * when non-empty, tells the provider which tools it may call -- empty preserves every pre-existing
 * caller's exact behavior (the 5-arg constructor below), including never adding a {@code "tools"}
 * field to the wire request at all (see {@code AnthropicLlmProvider}/{@code OpenAiLlmProvider}).
 */
public record LlmCompletionRequest(
        String model,
        String systemPrompt,
        List<LlmMessage> messages,
        double temperature,
        int maxOutputTokens,
        List<ToolDefinition> tools) {

    public LlmCompletionRequest(String model, String systemPrompt, List<LlmMessage> messages, double temperature, int maxOutputTokens) {
        this(model, systemPrompt, messages, temperature, maxOutputTokens, List.of());
    }
}
