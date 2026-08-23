package com.aiagent.platform.tool;

/** Thrown only by {@link ToolRegistry#require}; {@link ToolExecutor} itself never lets an unknown tool name reach here -- see its Javadoc for why a request-time unknown tool is instead reported as a safe {@code ToolResult} failure. */
public class ToolNotFoundException extends RuntimeException {

    public ToolNotFoundException(String toolName) {
        super("Unknown tool: " + toolName);
    }
}
