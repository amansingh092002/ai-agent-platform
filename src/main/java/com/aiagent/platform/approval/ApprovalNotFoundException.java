package com.aiagent.platform.approval;

/** Thrown when an approval doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design (matches {@code AgentNotFoundException}). */
public class ApprovalNotFoundException extends RuntimeException {

    public ApprovalNotFoundException() {
        super("Approval request not found");
    }
}
