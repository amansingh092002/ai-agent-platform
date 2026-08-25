package com.aiagent.platform.voice.realtime;

import java.util.UUID;

/** The outcome of one {@code RealtimeAgentTurn#run} call -- see each factory's Javadoc for exactly when the orchestrator should reach for it. */
public record RealtimeAgentTurnResult(Kind kind, String finalText, UUID approvalId, String transferReason) {

    public enum Kind {
        /** A final text answer was produced (and already spoken incrementally as it streamed) and persisted. */
        COMPLETED,
        /** A tool call paused for human approval -- mirrors {@code ChatService}'s identical state; the user message was persisted, the assistant reply will be once/if it resolves. */
        APPROVAL_REQUIRED,
        /** {@code transfer_to_human} fired during this turn -- the caller should transfer the live call immediately, exactly like the K2 non-streaming path. */
        TRANSFER,
        /** The turn was interrupted (barge-in) before it could finish -- nothing was spoken beyond what the caller already had forwarded via {@link RealtimeAgentTurnListener}, nothing was persisted. */
        ABORTED_STALE,
        /** No {@link com.aiagent.platform.llm.StreamingLlmProvider} is registered for this agent's configured provider, or the very first round failed before anything was spoken/executed -- safe to retry the ENTIRE turn through the existing non-streaming {@code VoiceChatService#handleTurn} path. */
        FALLBACK_REQUIRED,
        /** A failure occurred after some output had already been produced -- re-generating from scratch would risk a confusing, contradictory reply, so the turn ends gracefully with {@link #finalText} as a safe fallback message instead. */
        FAILED
    }

    public static RealtimeAgentTurnResult completed(String finalText) {
        return new RealtimeAgentTurnResult(Kind.COMPLETED, finalText, null, null);
    }

    public static RealtimeAgentTurnResult approvalRequired(UUID approvalId) {
        return new RealtimeAgentTurnResult(Kind.APPROVAL_REQUIRED, null, approvalId, null);
    }

    public static RealtimeAgentTurnResult transfer(String reason) {
        return new RealtimeAgentTurnResult(Kind.TRANSFER, null, null, reason);
    }

    public static RealtimeAgentTurnResult abortedStale() {
        return new RealtimeAgentTurnResult(Kind.ABORTED_STALE, null, null, null);
    }

    public static RealtimeAgentTurnResult fallbackRequired() {
        return new RealtimeAgentTurnResult(Kind.FALLBACK_REQUIRED, null, null, null);
    }

    public static RealtimeAgentTurnResult failed(String safeFallbackMessage) {
        return new RealtimeAgentTurnResult(Kind.FAILED, safeFallbackMessage, null, null);
    }
}
