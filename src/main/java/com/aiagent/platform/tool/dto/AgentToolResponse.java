package com.aiagent.platform.tool.dto;

import com.aiagent.platform.tool.ToolExecutionPolicy;
import java.time.LocalDateTime;
import java.util.UUID;

/** One agent's persisted configuration for one tool -- returned by {@code GET .../tools} (only tools with a row; see {@code AvailableToolResponse} for the full catalog merged with enablement). {@code policy} is {@code null} when this agent uses {@code ToolPolicyEngine}'s risk-based default rather than an explicit override. */
public record AgentToolResponse(
        UUID id,
        UUID agentId,
        String toolName,
        boolean enabled,
        String configurationJson,
        ToolExecutionPolicy policy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
