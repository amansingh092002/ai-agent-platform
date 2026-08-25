package com.aiagent.platform.trace;

/**
 * Lifecycle of one {@link AgentTrace}. A trace must never be left stuck in {@link #RUNNING} --
 * {@code TraceRecorder} finalizes it (to one of the other four values) on every path out of the
 * runtime it is observing: normal completion, a tool/provider failure, a quota/rate-limit
 * rejection, an approval pause, a voice barge-in cancellation. See {@code TraceRecorder}'s
 * Javadoc for exactly where each transition happens.
 */
public enum AgentTraceStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    APPROVAL_PAUSED,
    CANCELED
}
