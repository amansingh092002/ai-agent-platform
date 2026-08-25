package com.aiagent.platform.tool;

import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.ToolCall;
import java.util.List;
import java.util.UUID;

/**
 * Everything needed to create a persisted approval record AND later resume this exact paused
 * round -- returned by {@link AgentRuntime} as plain data, with zero knowledge of the {@code
 * approval} package (that package depends on {@code tool}, never the other way around, so
 * {@link AgentRuntime} and {@code ApprovalService} can never form a circular bean dependency).
 *
 * <p>{@link #remainingToolCalls()} are sibling tool calls from the SAME original LLM response
 * that had not yet been reached when the loop paused on {@link #toolCall()} -- see {@link
 * AgentRuntime#resume} for how each is re-evaluated fresh once this one resolves.
 */
public record PendingApproval(
        UUID organizationId,
        UUID agentId,
        UUID conversationId,
        ToolCall toolCall,
        List<ToolCall> remainingToolCalls,
        List<LlmMessage> workingMessages,
        String memoryContext,
        String knowledgeContext,
        int toolCallsExecutedSoFar,
        int loopIterationSoFar) {
}
