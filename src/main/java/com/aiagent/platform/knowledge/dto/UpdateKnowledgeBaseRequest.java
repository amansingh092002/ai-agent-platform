package com.aiagent.platform.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Same shape as {@link CreateKnowledgeBaseRequest} -- full replacement, matching {@code UpdateAgentRequest}'s convention. */
public record UpdateKnowledgeBaseRequest(@NotBlank @Size(max = 150) String name, @Size(max = 1000) String description) {
}
