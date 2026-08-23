package com.aiagent.platform.tool;

/** Thrown by {@link ToolArgumentValidator}; caught only by {@link ToolExecutor}, which turns it into a safe {@code ToolResult} failure -- never lets a malformed tool call crash the request. {@link #getMessage()} is always safe to relay back to the LLM/log verbatim. */
public class ToolArgumentValidationException extends RuntimeException {

    public ToolArgumentValidationException(String message) {
        super(message);
    }
}
