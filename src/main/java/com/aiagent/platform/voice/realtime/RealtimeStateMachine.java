package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.voice.RealtimeAudioState;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for which {@link RealtimeAudioState} transitions are legal -- see
 * the phase's explicit "invalid state transitions must be rejected safely" requirement.
 * Deliberately a plain, static, side-effect-free graph (no Spring bean, no per-session state) so
 * it can be reused identically by both {@link RealtimeSessionContext} (the real, mutable
 * per-connection state) and tests that want to assert on the graph itself.
 */
final class RealtimeStateMachine {

    private static final Map<RealtimeAudioState, Set<RealtimeAudioState>> ALLOWED = buildGraph();

    private RealtimeStateMachine() {
    }

    static boolean isValidTransition(RealtimeAudioState from, RealtimeAudioState to) {
        if (from == to) {
            return false; // not a transition -- callers treat "already there" as a separate, non-erroring no-op
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    private static Map<RealtimeAudioState, Set<RealtimeAudioState>> buildGraph() {
        Map<RealtimeAudioState, Set<RealtimeAudioState>> graph = new EnumMap<>(RealtimeAudioState.class);
        graph.put(RealtimeAudioState.IDLE, EnumSet.of(
                RealtimeAudioState.LISTENING, RealtimeAudioState.ENDING, RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.LISTENING, EnumSet.of(
                // SPEAKING is reachable directly (not only via THINKING) for a canned response
                // that needs no LLM call at all -- most notably the call-opening greeting, which
                // is spoken the instant the stream connects, before any utterance exists to think about.
                RealtimeAudioState.THINKING, RealtimeAudioState.SPEAKING,
                RealtimeAudioState.ENDING, RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.THINKING, EnumSet.of(
                RealtimeAudioState.SPEAKING, RealtimeAudioState.TOOL_EXECUTING, RealtimeAudioState.WAITING_APPROVAL,
                RealtimeAudioState.LISTENING, RealtimeAudioState.ENDING, RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.SPEAKING, EnumSet.of(
                RealtimeAudioState.INTERRUPTED, RealtimeAudioState.LISTENING, RealtimeAudioState.ENDING,
                RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.INTERRUPTED, EnumSet.of(
                RealtimeAudioState.LISTENING, RealtimeAudioState.ENDING, RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.TOOL_EXECUTING, EnumSet.of(
                RealtimeAudioState.SPEAKING, RealtimeAudioState.WAITING_APPROVAL, RealtimeAudioState.LISTENING,
                RealtimeAudioState.ENDING, RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.WAITING_APPROVAL, EnumSet.of(
                RealtimeAudioState.SPEAKING, RealtimeAudioState.LISTENING, RealtimeAudioState.ENDING,
                RealtimeAudioState.FAILED, RealtimeAudioState.ENDED));
        graph.put(RealtimeAudioState.ENDING, EnumSet.of(RealtimeAudioState.ENDED, RealtimeAudioState.FAILED));
        graph.put(RealtimeAudioState.ENDED, Set.of()); // terminal
        graph.put(RealtimeAudioState.FAILED, Set.of()); // terminal
        return graph;
    }
}
