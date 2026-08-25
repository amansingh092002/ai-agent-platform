package com.aiagent.platform.tool;

import com.aiagent.platform.llm.LlmCompletionResponse;
import java.util.List;

/**
 * Exactly one of {@link #response}/{@link #pendingApproval} is non-null. {@code ChatService}
 * branches on {@link #isPendingApproval()} -- see its Javadoc.
 *
 * <p>{@link #steps()} (Phase L) is a purely observational by-product of THIS invocation of
 * {@link AgentRuntime#execute}/{@link AgentRuntime#resume} -- never null, empty when nothing
 * notable happened. It carries zero authority: {@code trace.TraceRecorder} is free to drop it on
 * a persistence failure without affecting the customer-facing {@link #response}/{@link
 * #pendingApproval} this record also carries. The two-arg factories below are kept for any
 * caller that does not care about tracing (defaulting to an empty list), so no pre-existing
 * caller or test needs to change.
 */
public record AgentRuntimeResult(LlmCompletionResponse response, PendingApproval pendingApproval, List<TraceStepRecord> steps) {

    public boolean isPendingApproval() {
        return pendingApproval != null;
    }

    public static AgentRuntimeResult completed(LlmCompletionResponse response) {
        return new AgentRuntimeResult(response, null, List.of());
    }

    public static AgentRuntimeResult completed(LlmCompletionResponse response, List<TraceStepRecord> steps) {
        return new AgentRuntimeResult(response, null, steps);
    }

    public static AgentRuntimeResult pendingApproval(PendingApproval pendingApproval) {
        return new AgentRuntimeResult(null, pendingApproval, List.of());
    }

    public static AgentRuntimeResult pendingApproval(PendingApproval pendingApproval, List<TraceStepRecord> steps) {
        return new AgentRuntimeResult(null, pendingApproval, steps);
    }
}
