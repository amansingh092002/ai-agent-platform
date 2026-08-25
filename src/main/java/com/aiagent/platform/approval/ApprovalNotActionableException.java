package com.aiagent.platform.approval;

/** Thrown when approve/reject/cancel is attempted on an approval that is no longer {@code PENDING} (already decided, already expired, or lost a concurrent double-approval race) -- always a safe, generic message; never reveals who else acted on it. */
public class ApprovalNotActionableException extends RuntimeException {

    public ApprovalNotActionableException() {
        super("This approval request has already been processed or is no longer pending");
    }
}
