package com.aiagent.platform.tool;

import java.util.Map;

/**
 * Admin/frontend-facing description of a {@link Tool}, kept deliberately separate from {@link
 * ToolDefinition} (the LLM-facing, provider-neutral wire shape) -- a tool's category, risk
 * level, and configuration schema are never sent to a provider and never influence what the
 * model sees; they exist only for {@code AgentToolService}/the dashboard's Tools tab.
 *
 * <p>{@code configurationSchema} uses the exact same flat {@code {type, properties, required}}
 * shape as {@link ToolDefinition#inputSchema()} and is validated by the same {@link
 * ToolArgumentValidator} -- one small schema validator serves both tool-call arguments and
 * tool configuration, rather than building a second one. {@code null} when {@code
 * requiresConfiguration} is {@code false}.
 */
public record ToolMetadata(
        String displayName,
        ToolCategory category,
        ToolRiskLevel riskLevel,
        boolean requiresConfiguration,
        Map<String, Object> configurationSchema) {
}
