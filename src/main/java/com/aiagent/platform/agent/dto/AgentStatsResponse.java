package com.aiagent.platform.agent.dto;

import java.util.UUID;

public record AgentStatsResponse(
        UUID agentId,
        long totalConversations,
        long activeConversations,
        long totalMessages,
        long totalTokens,
        long successfulRequests,
        long failedRequests) {
}
