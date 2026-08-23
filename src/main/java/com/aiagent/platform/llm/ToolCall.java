package com.aiagent.platform.llm;

/**
 * One tool invocation requested by an LLM, normalized from either provider's own wire shape
 * (Anthropic's {@code tool_use} content block; OpenAI's {@code tool_calls} array entry) into one
 * application-level representation. {@code argumentsJson} is the raw, UNVALIDATED JSON the model
 * produced -- it is data, never trusted, and must be validated against the tool's declared
 * schema (see {@code com.aiagent.platform.tool.ToolArgumentValidator}) before use.
 */
public record ToolCall(String id, String toolName, String argumentsJson) {
}
