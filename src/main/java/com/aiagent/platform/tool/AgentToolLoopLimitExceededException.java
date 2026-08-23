package com.aiagent.platform.tool;

/** Thrown by {@link AgentRuntime} when the tool-calling loop exhausts its configured maximum iterations without the model ever producing a final text answer -- a hard, mandatory ceiling (never an infinite loop), mapped by {@code GlobalExceptionHandler} to the same safe 502 family as {@code LlmProviderException}. */
public class AgentToolLoopLimitExceededException extends RuntimeException {

    public AgentToolLoopLimitExceededException() {
        super("The AI agent could not complete this request within the allowed number of tool-calling steps");
    }
}
