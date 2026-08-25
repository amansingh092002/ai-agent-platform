package com.aiagent.platform.tool;

/**
 * The three actions {@link ToolPolicyEngine} can decide for one tool call. Never decided by the
 * LLM -- the backend policy engine is the sole authority (see its Javadoc).
 */
public enum ToolExecutionPolicy {
    /** Runs immediately through the existing {@link ToolExecutor}, exactly like Phase C/D. */
    AUTO_EXECUTE,
    /** Paused: an {@code ApprovalRequest} is created and the chat request ends safely without executing anything. */
    REQUIRE_APPROVAL,
    /** Never executes; the model receives a safe denial result and may still produce a final answer. */
    DENY
}
