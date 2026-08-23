package com.aiagent.platform.agent.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Never carries provider API keys/secrets -- there is nothing on {@code Agent} to leak in the first place; credentials live only in provider-adapter configuration (see {@code OpenAiLlmProvider}/{@code AnthropicLlmProvider}). */
public record AgentResponse(
        UUID id,
        UUID organizationId,
        String name,
        String description,
        String systemPrompt,
        String provider,
        String model,
        Double temperature,
        Integer maxTokens,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
