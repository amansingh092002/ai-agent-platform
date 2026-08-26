package com.aiagent.platform.trace;

/**
 * A controlled, small enum -- deliberately not open-ended -- so a trace timeline is always
 * renderable generically by step type without per-tool/per-provider frontend special-casing. See
 * the phase spec's own explicit "do not blindly copy this schema" permission: this is trimmed
 * down from the suggested list (no separate {@code TOOL_RESULT}/{@code PROVIDER_CALL} -- one
 * {@link #TOOL_CALL} step already carries both the call and its result, see {@code
 * TraceRecorder}).
 */
public enum TraceStepType {
    REQUEST,
    MEMORY_RETRIEVAL,
    RAG_RETRIEVAL,
    LLM_CALL,
    TOOL_CALL,
    APPROVAL,
    FINAL_RESPONSE,
    ERROR,
    /** Phase M: a {@code GuardrailEngine} decision worth surfacing in the trace (a block/deny/escalate/redact, or a flagged allow) -- see {@code TraceStepRecord#guardrail}. */
    GUARDRAIL
}
