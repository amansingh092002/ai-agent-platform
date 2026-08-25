package com.aiagent.platform.trace;

/** Thrown when a trace has no recorded {@code REQUEST} step to replay from (e.g. its originating write failed -- tracing is best-effort, see {@code TraceRecorder}'s Javadoc). */
public class TraceReplayNotAvailableException extends RuntimeException {

    public TraceReplayNotAvailableException() {
        super("This trace has no recorded request to replay");
    }
}
