package com.aiagent.platform.llm;

/**
 * Provider-neutral STREAMING completion -- a separate interface from {@link LlmProvider}, which
 * remains completely unmodified and is still what every existing (non-voice) caller uses (see the
 * phase's explicit "do not break the existing non-streaming LlmProvider contract" requirement).
 *
 * <p>Usage accounting for a streamed call still goes through {@link LlmUsageGuard} -- see {@link
 * LlmUsageGuard#reserveForStreamingCompletion} / {@link LlmUsageGuard#finalizeStreamingCompletion},
 * a clean, additive extension of the exact same quota-check-and-reserve / finalize transactions
 * {@link LlmUsageGuard#executeCompletion} already uses, so quota logic is never duplicated.
 *
 * <p><strong>Event shape (Real-Time Voice V3):</strong> a tool call is announced by {@link
 * StreamingLlmListener#onToolCallStart} (carrying the provider-assigned call id and tool name --
 * neither of which is known from a plain text delta) BEFORE any {@link
 * StreamingLlmListener#onToolCallArgumentsDelta} for the same {@code blockIndex} arrives, and is
 * closed out by {@link StreamingLlmListener#onToolCallComplete} once the model has finished
 * streaming that call's arguments -- only then is the accumulated JSON safe to parse/execute (see
 * {@code StreamingToolCallAssembler}, which does exactly this accumulation). Nothing outside a
 * provider adapter ever sees the provider's own raw SSE/event-stream shape -- {@code
 * AnthropicStreamingLlmProvider} translates Anthropic's {@code content_block_start}/{@code
 * content_block_delta}/{@code content_block_stop} events into these calls itself.
 *
 * <p><strong>Cancellation (see {@link StreamingHandle#cancel()}):</strong> an intentional
 * cancellation (a caller-initiated barge-in, never a provider failure) is reported via {@link
 * StreamingLlmListener#onCanceled()} instead of {@link StreamingLlmListener#onError}, specifically
 * so a caller's usage-finalization code can record it as a deliberate stop (see the phase's
 * explicit "do NOT treat cancellation as provider failure" requirement) rather than a failure.
 */
public interface StreamingLlmProvider {

    LlmProviderType getProviderType();

    /** Starts a streaming generation; never throws -- a failure to even start is reported via {@link StreamingLlmListener#onError}. */
    StreamingHandle startGeneration(LlmCompletionRequest request, StreamingLlmListener listener);

    interface StreamingHandle {
        /** Immediately stops the generation and closes the underlying connection -- idempotent. Guarantees {@link StreamingLlmListener#onCanceled()} fires instead of {@link StreamingLlmListener#onComplete}/{@link StreamingLlmListener#onError} for this generation, as long as it hasn't already terminated. */
        void cancel();
    }

    interface StreamingLlmListener {

        /** One incremental piece of assistant TEXT as the model generates it -- never markdown-stripped or chunked here; that is a caller concern (see {@code IncrementalSpokenTextChunker}). */
        void onTextDelta(String textDelta);

        /** A new tool call has started at {@code blockIndex} (a response may contain more than one, sequentially) -- {@code toolCallId}/{@code toolName} are both final and known from this point on. */
        void onToolCallStart(int blockIndex, String toolCallId, String toolName);

        /** One incremental fragment of {@code blockIndex}'s arguments JSON -- accumulates; not guaranteed to be valid/complete JSON until {@link #onToolCallComplete} fires for the same index. */
        void onToolCallArgumentsDelta(int blockIndex, String partialJsonDelta);

        /** {@code blockIndex}'s tool call has finished streaming -- its accumulated arguments JSON is now complete (though not yet guaranteed well-formed; see {@code StreamingToolCallAssembler}). */
        void onToolCallComplete(int blockIndex);

        /** Fired once, after the model has finished generating (before {@link #onComplete}) -- the authoritative token counts for this generation. */
        void onUsage(int inputTokens, int outputTokens);

        /** The generation finished normally (all text/tool-call events for this round have already been delivered). */
        void onComplete();

        /**
         * An intentional, caller-initiated cancellation (barge-in) -- see the interface Javadoc.
         * Never fired together with {@link #onComplete}/{@link #onError} for the same generation.
         * {@code inputTokensSoFar}/{@code outputTokensSoFar} are best-effort -- whatever the
         * provider had already reported before cancellation (often {@code inputTokensSoFar} only,
         * since output usage is typically reported near the very end of a generation) -- never
         * fabricated, so a caller finalizing quota usage on cancellation records honest, possibly
         * partial numbers rather than inventing a count (see the phase's explicit "do not invent
         * token counts" requirement).
         */
        void onCanceled(int inputTokensSoFar, int outputTokensSoFar);

        void onError(Throwable error);
    }
}
