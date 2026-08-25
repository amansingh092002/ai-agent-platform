package com.aiagent.platform.voice;

/**
 * The realtime voice turn-taking state machine (see {@link RealtimeVoiceOrchestrator}). Persisted
 * on {@link VoiceSession#getRealtimeStatus()} only as a coarse, occasionally-updated snapshot for
 * observability/recovery -- the authoritative, transition-validated state lives in memory in
 * {@link RealtimeSessionContext}, since a real-time call transitions states far faster than a
 * database write should ever be on the hot path.
 */
public enum RealtimeAudioState {
    /** Stream connected, nothing has happened yet. */
    IDLE,
    /** Waiting for/receiving caller audio; streaming STT is active. */
    LISTENING,
    /** A finalized utterance is being run through {@code VoiceChatService}/{@code ChatService}. */
    THINKING,
    /** The agent's reply is being synthesized and/or played back to the caller. */
    SPEAKING,
    /** The caller began speaking while {@link #SPEAKING} -- playback is being torn down. */
    INTERRUPTED,
    /** A tool call is in flight as part of the current turn (a {@code ChatService} internal, surfaced here only for observability). */
    TOOL_EXECUTING,
    /** A {@code REQUIRE_APPROVAL} tool call is pending a human decision. */
    WAITING_APPROVAL,
    /** Graceful shutdown in progress (max duration, normal goodbye, transfer). */
    ENDING,
    /** Terminal -- the stream is closed. */
    ENDED,
    /** Terminal -- the session failed unrecoverably (provider error, protocol violation). */
    FAILED
}
