package com.aiagent.platform.tool;

/**
 * What a {@link Tool} itself returns from {@link Tool#execute} -- deliberately does not carry a
 * tool-call id (a tool has no business knowing which specific call it's answering; {@link
 * ToolExecutor} attaches that when building the wire-level {@code
 * com.aiagent.platform.llm.ToolResult} the LLM actually sees). {@code errorMessage} must always
 * be a safe, user/LLM-facing string -- never a raw exception message.
 */
public record ToolExecutionOutcome(boolean success, String resultJson, String errorMessage) {

    public static ToolExecutionOutcome success(String resultJson) {
        return new ToolExecutionOutcome(true, resultJson, null);
    }

    public static ToolExecutionOutcome failure(String errorMessage) {
        return new ToolExecutionOutcome(false, null, errorMessage);
    }
}
