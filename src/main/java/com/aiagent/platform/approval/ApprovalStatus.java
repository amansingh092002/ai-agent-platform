package com.aiagent.platform.approval;

/**
 * {@code PENDING} is the only non-terminal status. Valid transitions: {@code PENDING ->
 * APPROVED} (compare-and-set, see {@code ApprovalService#transitionToApproved}) {@code ->
 * EXECUTED}/{@code FAILED}; {@code PENDING -> REJECTED}; {@code PENDING -> EXPIRED} (lazily, on
 * next access past {@code expiresAt}). Every other status is terminal.
 */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED,
    EXECUTED,
    FAILED
}
