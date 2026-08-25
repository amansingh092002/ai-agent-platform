package com.aiagent.platform.tool.dto;

import com.aiagent.platform.tool.ToolExecutionPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** One entry of a bulk {@code PUT .../tools} request. {@code toolName} is validated against the live {@code ToolRegistry} by {@code AgentToolService}, never trusted as-is. {@code policy} is optional -- {@code null} means "use {@code ToolPolicyEngine}'s safe, risk-based default." */
public record AgentToolRequest(@NotBlank String toolName, @NotNull Boolean enabled, String configurationJson, ToolExecutionPolicy policy) {
}
