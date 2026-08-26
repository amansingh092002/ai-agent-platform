package com.aiagent.platform.journey;

/**
 * {@code PENDING} is the only claimable state -- {@link JourneyScheduler} atomically transitions
 * a due {@code PENDING} row to {@code PROCESSING} before touching anything else (see {@code
 * JourneyExecutionRepository#claimDue}'s Javadoc for the exact multi-instance-safe mechanism).
 * {@code PROCESSING} should be transient (one bounded action, then the runner persists the next
 * state); a process crash between claim and persist leaving a row stuck in {@code PROCESSING} is
 * a documented V1 limitation requiring manual recovery, not an automated sweep (see the phase
 * report's "remaining limitations").
 */
public enum JourneyExecutionStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    CANCELED,
    EXPIRED,
    FAILED
}
