package com.aiagent.platform.tool;

import com.aiagent.platform.llm.LlmProviderType;

/**
 * One observability data point about a step {@link AgentRuntime}'s loop just performed -- plain
 * data, with zero dependency on the {@code trace} package's persistence model. {@link
 * AgentRuntime} builds these up purely as a side observation of its own existing loop (see
 * {@link AgentRuntimeResult#steps()}); it has no idea anything downstream ever reads or persists
 * them. This is the mechanism that lets Phase L's trace system observe the real tool-calling loop
 * without introducing a second loop or changing this class's public constructor/signatures.
 *
 * <p>{@code inputSummary}/{@code outputSummary}/{@code errorMessage} must already be safe,
 * bounded strings by the time they reach here (tool arguments/results are already validated/
 * size-capped by {@code ToolExecutor}; LLM text is truncated by the caller building this record)
 * -- {@code trace.TraceRecorder} applies one more redaction pass before persisting, but this
 * class does not itself guarantee redaction.
 */
public record TraceStepRecord(
        StepType stepType,
        String name,
        boolean success,
        long durationMs,
        LlmProviderType provider,
        String model,
        Integer inputTokens,
        Integer outputTokens,
        String inputSummary,
        String outputSummary,
        String errorMessage) {

    public enum StepType {
        REQUEST,
        MEMORY_RETRIEVAL,
        RAG_RETRIEVAL,
        LLM_CALL,
        TOOL_CALL,
        APPROVAL,
        FINAL_RESPONSE,
        ERROR
    }

    public static TraceStepRecord llmCall(
            boolean success, long durationMs, LlmProviderType provider, String model, int inputTokens, int outputTokens, String errorMessage) {
        return new TraceStepRecord(StepType.LLM_CALL, "llm_completion", success, durationMs, provider, model, inputTokens, outputTokens, null, null, errorMessage);
    }

    public static TraceStepRecord toolCall(
            String toolName, boolean success, long durationMs, String inputSummary, String outputSummary, String errorMessage) {
        return new TraceStepRecord(StepType.TOOL_CALL, toolName, success, durationMs, null, null, null, null, inputSummary, outputSummary, errorMessage);
    }
}
