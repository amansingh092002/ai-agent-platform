package com.aiagent.platform.trace;

/**
 * What KIND of run produced an {@link AgentTrace} -- orthogonal to {@code channel} (see {@link
 * AgentTrace#getChannel()}). A real customer conversation on any channel is {@link #CHAT} or
 * {@link #VOICE_TURN}; {@link #EVALUATION} and {@link #REPLAY} are the two Phase L execution
 * modes that always run with {@code dryRun=true} (see {@code ToolExecutionContext}) and must
 * never be confused with a real customer interaction when read back later.
 */
public enum AgentTraceExecutionType {
    CHAT,
    VOICE_TURN,
    EVALUATION,
    REPLAY
}
