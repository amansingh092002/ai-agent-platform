package com.aiagent.platform.knowledge.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/** Full-replacement semantics (matches the endpoint's PUT verb): the agent's knowledge base set becomes exactly this list. An empty list detaches every knowledge base. */
public record UpdateAgentKnowledgeBasesRequest(@NotNull List<UUID> knowledgeBaseIds) {
}
