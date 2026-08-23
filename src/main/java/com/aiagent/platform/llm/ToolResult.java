package com.aiagent.platform.llm;

/**
 * The outcome of executing one {@link ToolCall}, in the shape sent back to the LLM as the next
 * turn's tool-result message. {@code resultJson} is {@code null} on failure; {@code
 * errorMessage} is always a safe, already-sanitized string (never a raw exception message or
 * stack trace -- see {@code com.aiagent.platform.tool.ToolExecutor}).
 */
public record ToolResult(String toolCallId, String toolName, String resultJson, boolean success, String errorMessage) {

    public static ToolResult success(String toolCallId, String toolName, String resultJson) {
        return new ToolResult(toolCallId, toolName, resultJson, true, null);
    }

    public static ToolResult failure(String toolCallId, String toolName, String errorMessage) {
        return new ToolResult(toolCallId, toolName, null, false, errorMessage);
    }
}
