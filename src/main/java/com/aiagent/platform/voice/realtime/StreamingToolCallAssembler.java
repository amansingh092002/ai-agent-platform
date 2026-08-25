package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.llm.ToolCall;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.ObjectMapper;

/**
 * Assembles one or more concurrent {@link ToolCall}s from {@link
 * com.aiagent.platform.llm.StreamingLlmProvider}'s indexed start/arguments-delta/complete events
 * -- see that interface's Javadoc for the event contract this class consumes. A fresh instance is
 * used per LLM streaming round (never reused across rounds), mirroring the fact that Anthropic's
 * own block indices restart at 0 for each new generation.
 *
 * <p><strong>Never executes a tool from speculative partial JSON</strong> (the phase's explicit
 * requirement): {@link #onArgumentsDelta} only accumulates; the accumulated text is validated as
 * JSON for the first time in {@link #onComplete}, once the provider has signaled that block is
 * finished. A call whose arguments are malformed, or whose accumulated size ever exceeds {@link
 * #MAX_ARGUMENTS_CHARS}, is reported as {@link AssemblyResult#isMalformed()} rather than ever being
 * hand ed to {@code ToolCallResolver}/{@code ToolExecutor} -- the caller is expected to turn that
 * into a safe, immediate tool-failure result instead, exactly like an unrecognized tool name
 * already is.
 */
public class StreamingToolCallAssembler {

    /** A generous but real bound -- large enough for any legitimate tool this platform ships, small enough that a runaway/malicious stream can never grow unbounded in memory. */
    private static final int MAX_ARGUMENTS_CHARS = 20_000;

    private final Map<Integer, PartialCall> byIndex = new LinkedHashMap<>();
    private final ObjectMapper objectMapper;

    public StreamingToolCallAssembler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void onStart(int blockIndex, String toolCallId, String toolName) {
        byIndex.put(blockIndex, new PartialCall(toolCallId, toolName));
    }

    /** Silently ignores a delta for an index that was never started, or one already marked oversized -- defensive against a malformed/out-of-order stream, never throws. */
    public void onArgumentsDelta(int blockIndex, String partialJsonDelta) {
        PartialCall partial = byIndex.get(blockIndex);
        if (partial == null || partial.oversized || partialJsonDelta == null) {
            return;
        }
        if (partial.arguments.length() + partialJsonDelta.length() > MAX_ARGUMENTS_CHARS) {
            partial.oversized = true;
            return;
        }
        partial.arguments.append(partialJsonDelta);
    }

    /** @return empty if {@code blockIndex} was never a tool call (e.g. a plain text block's own completion event) -- callers must treat that as "nothing to do," never an error. */
    public Optional<AssemblyResult> onComplete(int blockIndex) {
        PartialCall partial = byIndex.remove(blockIndex);
        if (partial == null) {
            return Optional.empty();
        }
        if (partial.oversized) {
            return Optional.of(AssemblyResult.malformed(partial.id, partial.name, "Tool call arguments exceeded the maximum allowed size"));
        }
        String json = partial.arguments.isEmpty() ? "{}" : partial.arguments.toString();
        try {
            objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            return Optional.of(AssemblyResult.malformed(partial.id, partial.name, "Tool call arguments were not valid JSON"));
        }
        return Optional.of(AssemblyResult.ready(new ToolCall(partial.id, partial.name, json)));
    }

    private static final class PartialCall {
        private final String id;
        private final String name;
        private final StringBuilder arguments = new StringBuilder();
        private boolean oversized = false;

        private PartialCall(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /**
     * {@link #toolCall()} is ALWAYS populated, even when {@link #isMalformed()} -- with a safe
     * {@code "{}"} placeholder for the arguments in that case -- since Anthropic's protocol
     * requires every {@code tool_use} block to be echoed back verbatim alongside its {@code
     * tool_result} in the next request; callers must still never actually EXECUTE a malformed
     * call (see the class Javadoc), only echo-and-fail it.
     */
    public record AssemblyResult(ToolCall toolCall, String malformedReason) {

        static AssemblyResult ready(ToolCall call) {
            return new AssemblyResult(call, null);
        }

        static AssemblyResult malformed(String toolCallId, String toolName, String reason) {
            return new AssemblyResult(new ToolCall(toolCallId, toolName, "{}"), reason);
        }

        public boolean isMalformed() {
            return malformedReason != null;
        }
    }
}
