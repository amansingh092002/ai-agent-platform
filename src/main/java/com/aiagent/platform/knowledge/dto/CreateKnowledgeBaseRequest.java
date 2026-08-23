package com.aiagent.platform.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateKnowledgeBaseRequest(@NotBlank @Size(max = 150) String name, @Size(max = 1000) String description) {
}
