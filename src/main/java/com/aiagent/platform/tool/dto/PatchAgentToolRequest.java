package com.aiagent.platform.tool.dto;

import com.aiagent.platform.tool.ToolExecutionPolicy;

/** Partial update for one tool (path carries {@code toolName}) -- every field optional; a {@code null} field leaves that column unchanged (there is no way to explicitly clear {@code policy} back to "use the default" via this endpoint in this phase -- send a full {@code PUT} with {@code policy: null} instead). */
public record PatchAgentToolRequest(Boolean enabled, String configurationJson, ToolExecutionPolicy policy) {
}
