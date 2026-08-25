package com.aiagent.platform.tool.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Full-replacement semantics (matches the endpoint's PUT verb, same convention as {@code UpdateAgentKnowledgeBasesRequest}): the agent's tool configuration becomes exactly this list -- any registered tool omitted here ends up disabled. */
public record UpdateAgentToolsRequest(@NotNull @Valid List<AgentToolRequest> tools) {
}
