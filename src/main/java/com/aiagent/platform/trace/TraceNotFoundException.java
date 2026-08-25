package com.aiagent.platform.trace;

/** Thrown when a trace doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design (matches {@code ApprovalNotFoundException}). */
public class TraceNotFoundException extends RuntimeException {

    public TraceNotFoundException() {
        super("Trace not found");
    }
}
