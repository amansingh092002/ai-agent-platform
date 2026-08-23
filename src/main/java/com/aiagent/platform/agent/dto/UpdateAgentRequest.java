package com.aiagent.platform.agent.dto;

import com.aiagent.platform.llm.LlmProviderType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Replaces all mutable configuration fields (not a sparse/partial patch); {@code status} is managed via its own dedicated endpoint. */
public record UpdateAgentRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 1000) String description,
        @NotBlank @Size(max = 20_000) String systemPrompt,
        @NotNull LlmProviderType provider,
        @NotBlank @Size(max = 100) String model,
        @NotNull @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,
        @NotNull @Min(1) @Max(100_000) Integer maxTokens) {
}
