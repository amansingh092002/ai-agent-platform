package com.aiagent.platform.journey;

/**
 * {@code PENDING} is the only claimable state -- {@link JourneyScheduler} atomically transitions
 * a due {@code PENDING} row to {@code PROCESSING} before touching anything else (see {@code
 * JourneyExecutionRepository#claimDue}'s Javadoc for the exact multi-instance-safe mechanism).
 * {@code PROCESSING} should be transient (one bounded action, then the runner persists the next
 * state); a process crash between claim and persist leaving a row stuck in {@code PROCESSING} is
 * detected by age via {@link JourneyExecution#getProcessingStartedAt()} and swept to {@code
 * FAILED} (with {@code endedReason = "PROCESSING_TIMEOUT_MANUAL_REVIEW"}) by {@link
 * JourneyScheduler}'s recovery pass -- deliberately NEVER auto-retried, since whether the crashed
 * worker's action (e.g. a WhatsApp send) actually went out is unknown and blindly retrying could
 * double-send (see that scheduler's Javadoc).
 */
public enum JourneyExecutionStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    CANCELED,
    EXPIRED,
    FAILED
}
