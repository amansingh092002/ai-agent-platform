package com.aiagent.platform.llm.dto;

import java.util.UUID;

public record UsageByAgentResponse(UUID agentId, long totalRequests, long totalTokens) {
}
