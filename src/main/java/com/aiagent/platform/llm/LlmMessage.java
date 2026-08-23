package com.aiagent.platform.llm;

import java.util.List;

/**
 * One turn in the message list sent to an {@link LlmProvider}. The 2-arg constructor is the
 * original, still-canonical shape for a plain USER/ASSISTANT text turn -- every pre-existing call
 * site in this codebase keeps working unchanged. {@link #toolCalls}/{@link #toolResult} are
 * populated only for the two new turn shapes a tool-calling loop needs: an ASSISTANT turn that
 * requested one or more tools (see {@link #assistantToolCalls}), and a TOOL turn reporting one
 * tool's result back to the model (see {@link #toolResult(ToolResult)}).
 */
public record LlmMessage(LlmMessageRole role, String content, List<ToolCall> toolCalls, ToolResult toolResult) {

    public LlmMessage(LlmMessageRole role, String content) {
        this(role, content, List.of(), null);
    }

    public static LlmMessage assistantToolCalls(List<ToolCall> toolCalls) {
        return new LlmMessage(LlmMessageRole.ASSISTANT, "", toolCalls, null);
    }

    public static LlmMessage toolResult(ToolResult result) {
        return new LlmMessage(LlmMessageRole.TOOL, "", List.of(), result);
    }

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
