package com.aiagent.platform.tool;

import com.aiagent.platform.llm.ToolDefinition;
import tools.jackson.databind.JsonNode;

/**
 * A single, explicitly-registered capability an agent's LLM may invoke -- see {@link
 * ToolRegistry} for how implementations are discovered (Spring component scanning only; never
 * dynamic instantiation from any user- or LLM-supplied name) and {@link ToolExecutor} for how
 * {@link #execute} is actually invoked (argument validation, a timeout, and result-size
 * enforcement all happen there, not in each implementation).
 *
 * <p>Provider-agnostic by construction: a {@code Tool} never sees an Anthropic- or OpenAI-shaped
 * type. {@code arguments} is already schema-validated JSON by the time {@link #execute} is
 * called.
 */
public interface Tool {

    ToolDefinition definition();

    /**
     * Admin/frontend metadata (display name, category, risk level, configuration schema) --
     * see {@link ToolMetadata}'s Javadoc for why this is kept separate from {@link #definition()}.
     */
    ToolMetadata metadata();

    /**
     * Must not throw for ordinary failure conditions (nothing found, a downstream dependency
     * unavailable, etc.) -- return {@link ToolExecutionOutcome#failure} instead, matching {@code
     * LlmProvider#complete}'s equivalent "don't throw for normal failures" convention. Genuinely
     * unexpected exceptions are still caught defensively by {@link ToolExecutor}, but should not
     * be relied upon as this tool's normal error-reporting path.
     *
     * <p>{@code context} carries the trusted, authenticated scope for this call -- see its
     * Javadoc's security rule. Never derive organization/agent scope from {@code arguments}.
     */
    ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context);
}
