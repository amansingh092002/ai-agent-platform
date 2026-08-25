package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.llm.StreamingLlmProvider;
import com.aiagent.platform.voice.RealtimeAudioState;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The authoritative, in-memory, per-connection state for exactly one active realtime call --
 * never persisted in full (see {@link RealtimeAudioState}'s Javadoc for why). Held only for the
 * lifetime of one WebSocket connection, in {@link RealtimeSessionRegistry}.
 *
 * <p><strong>Turn versioning (stale-response protection):</strong> {@link #beginNewTurn()} is
 * called exactly once per fresh, finalized user utterance and returns a new, strictly increasing
 * turn id. Every asynchronous unit of work started for a turn (an LLM call, a tool execution, a
 * queued TTS chunk) must check {@link #isCurrentTurn(int)} before it is allowed to affect the
 * session -- e.g. before speaking a chunk of synthesized audio or applying a tool's result -- so a
 * turn that the caller has since interrupted can never "win" and speak over/after the new turn.
 * This is the mandatory mechanism described in the phase's "no audio/token/tool result from a
 * stale turn may incorrectly become the active response of a later turn" requirement.
 *
 * <p><strong>Thread-safety:</strong> inbound WebSocket frames for one Spring {@code
 * WebSocketSession} are delivered on a single thread at a time, but the LLM/tool-calling work a
 * finalized utterance triggers runs asynchronously on a different thread and can complete (or a
 * new inbound interruption can arrive) concurrently -- every mutating method here is {@code
 * synchronized} on this instance; this is a low-frequency control-plane object (state changes a
 * few times per conversational turn, not per audio frame), so simple mutual exclusion is
 * appropriate and does not become a throughput bottleneck.
 */
public class RealtimeSessionContext {

    private final UUID voiceSessionId;
    private final UUID organizationId;
    private final UUID agentId;
    private final String externalCallId;
    private final RealtimeAudioTransport transport;
    private final AtomicInteger turnVersion = new AtomicInteger(0);

    private volatile UUID conversationId;
    private RealtimeAudioState state = RealtimeAudioState.IDLE;
    private volatile Instant lastActivityAt = Instant.now();
    private volatile StreamingSpeechToTextProvider.StreamingSttSession sttSession;
    private volatile StreamingTextToSpeechProvider.StreamingTtsSession activeTtsSession;
    private volatile String transferPhoneNumber;
    private volatile StreamingLlmProvider.StreamingHandle activeLlmStream;

    public RealtimeSessionContext(
            UUID voiceSessionId, UUID organizationId, UUID agentId, String externalCallId, RealtimeAudioTransport transport) {
        this.voiceSessionId = voiceSessionId;
        this.organizationId = organizationId;
        this.agentId = agentId;
        this.externalCallId = externalCallId;
        this.transport = transport;
    }

    public UUID getVoiceSessionId() {
        return voiceSessionId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public String getExternalCallId() {
        return externalCallId;
    }

    public RealtimeAudioTransport getTransport() {
        return transport;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public synchronized RealtimeAudioState getState() {
        return state;
    }

    public Instant getLastActivityAt() {
        return lastActivityAt;
    }

    /** @return {@code true} if the transition was legal and applied; {@code false} if it was rejected (see {@link RealtimeStateMachine}) -- callers must treat a rejected transition as a safely-ignored no-op, never throw. */
    public synchronized boolean transitionTo(RealtimeAudioState newState) {
        lastActivityAt = Instant.now();
        if (state == newState) {
            return true; // idempotent no-op, not an error
        }
        if (!RealtimeStateMachine.isValidTransition(state, newState)) {
            return false;
        }
        state = newState;
        return true;
    }

    /** Starts a new turn, invalidating every previously in-flight one. Returns the new turn's id. */
    public int beginNewTurn() {
        return turnVersion.incrementAndGet();
    }

    public int currentTurnVersion() {
        return turnVersion.get();
    }

    /** Whether {@code turnId} is still the active turn -- async callbacks (LLM completion, a queued TTS chunk) must check this before acting. */
    public boolean isCurrentTurn(int turnId) {
        return turnVersion.get() == turnId;
    }

    public synchronized boolean isTerminal() {
        return state == RealtimeAudioState.ENDED || state == RealtimeAudioState.FAILED;
    }

    public StreamingSpeechToTextProvider.StreamingSttSession getSttSession() {
        return sttSession;
    }

    public void setSttSession(StreamingSpeechToTextProvider.StreamingSttSession sttSession) {
        this.sttSession = sttSession;
    }

    public StreamingTextToSpeechProvider.StreamingTtsSession getActiveTtsSession() {
        return activeTtsSession;
    }

    public void setActiveTtsSession(StreamingTextToSpeechProvider.StreamingTtsSession activeTtsSession) {
        this.activeTtsSession = activeTtsSession;
    }

    public String getTransferPhoneNumber() {
        return transferPhoneNumber;
    }

    public void setTransferPhoneNumber(String transferPhoneNumber) {
        this.transferPhoneNumber = transferPhoneNumber;
    }

    /** The in-flight streaming LLM round's cancel handle, if any -- lets a barge-in detected on a different thread (the STT callback) actively interrupt generation immediately, rather than relying solely on the next {@link #isCurrentTurn(int)} check (defense in depth -- see {@code RealtimeAgentTurn}/{@code RealtimeVoiceOrchestrator}). */
    public StreamingLlmProvider.StreamingHandle getActiveLlmStream() {
        return activeLlmStream;
    }

    public void setActiveLlmStream(StreamingLlmProvider.StreamingHandle activeLlmStream) {
        this.activeLlmStream = activeLlmStream;
    }
}
