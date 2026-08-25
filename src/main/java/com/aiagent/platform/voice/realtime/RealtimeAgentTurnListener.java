package com.aiagent.platform.voice.realtime;

/** Real-time, in-progress callbacks {@code RealtimeAgentTurn} fires WHILE a turn is still running -- lets the caller (the orchestrator) start speaking a chunk immediately rather than waiting for the whole turn to finish. */
public interface RealtimeAgentTurnListener {

    /** An already speech-formatted, ready-to-synthesize chunk of the assistant's reply. */
    void onSpeechChunk(String chunk);

    /** A tool is about to execute -- the caller may use this as a filler/holding cue point (see the phase's "one moment while I check that for you" requirement). */
    void onToolExecuting(String toolName);
}
