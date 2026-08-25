package com.aiagent.platform.tool.dto;

import com.aiagent.platform.tool.ToolCategory;
import com.aiagent.platform.tool.ToolExecutionPolicy;
import com.aiagent.platform.tool.ToolRiskLevel;
import java.util.Map;

/**
 * One entry of {@code GET .../available-tools}: every tool the platform has registered
 * ({@code ToolRegistry}), merged with this specific agent's current enablement/configuration (or
 * the defaults -- disabled, no configuration -- if the agent has never configured it). This is
 * the single response the Tools tab renders from; it never needs a second call to reconcile the
 * full catalog against what's enabled.
 *
 * <p>{@code policy} is the explicit per-agent override ({@code null} if none was ever set);
 * {@code effectivePolicy} is what {@code ToolPolicyEngine} would ACTUALLY decide for this tool
 * right now (the override if set, otherwise the safe risk-based default) -- always non-null, and
 * what the dashboard should display as "current policy."
 */
public record AvailableToolResponse(
        String toolName,
        String displayName,
        String description,
        ToolCategory category,
        ToolRiskLevel riskLevel,
        boolean requiresConfiguration,
        Map<String, Object> configurationSchema,
        boolean enabled,
        String configurationJson,
        ToolExecutionPolicy policy,
        ToolExecutionPolicy effectivePolicy) {
}
