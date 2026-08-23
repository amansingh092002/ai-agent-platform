package com.aiagent.platform.llm;

import java.util.Map;

/**
 * Machine-readable tool description sent to an {@link LlmProvider} so the model can decide
 * whether to invoke it. {@code inputSchema} is a plain JSON Schema object (e.g. {@code
 * {"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}}) represented
 * as a {@code Map} rather than a typed schema class -- both Anthropic's {@code input_schema} and
 * OpenAI's {@code parameters} fields accept exactly this shape verbatim, so one {@code Map} is
 * reused unchanged for both providers.
 */
public record ToolDefinition(String name, String description, Map<String, Object> inputSchema) {
}
