package com.aiagent.platform.router.dto;

/** A hypothetical turn's characteristics -- see {@code AgentModelRoutingService#explainRoute}. Never triggers an LLM call. */
public record RouteExplanationRequest(String input, boolean toolsOffered, boolean hasRagContext, boolean hasMemoryContext) {
}
