package com.aiagent.platform.agent.dto;

import com.aiagent.platform.agent.AgentStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateAgentStatusRequest(@NotNull AgentStatus status) {
}
