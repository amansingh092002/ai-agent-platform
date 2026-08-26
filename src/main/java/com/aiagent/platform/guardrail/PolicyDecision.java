package com.aiagent.platform.guardrail;

/**
 * The result of one {@link GuardrailEngine} check. {@code safeMessage} is always a
 * customer-safe, already-final string (never a raw reason code, never internal policy detail);
 * {@code reasonCode} is a short, stable machine identifier (e.g. {@code "blocked_topic"},
 * {@code "pii_detected"}) meant for {@code AgentTrace}/logs, never shown to the customer
 * directly. {@code flagged} is {@code true} only for the "allowed, but noteworthy" case (see
 * {@link GuardrailEngine#evaluateInput}'s prompt-injection-indicator handling) -- distinct from
 * a real {@link PolicyDecisionAction#DENY}/{@link PolicyDecisionAction#ESCALATE}.
 */
public record PolicyDecision(
        PolicyDecisionAction action,
        PolicyScope scope,
        String reasonCode,
        String safeMessage,
        String redactedText,
        boolean flagged) {

    private static final PolicyDecision ALLOW = new PolicyDecision(PolicyDecisionAction.ALLOW, PolicyScope.PLATFORM, null, null, null, false);

    public static PolicyDecision allow() {
        return ALLOW;
    }

    public static PolicyDecision allowFlagged(PolicyScope scope, String reasonCode) {
        return new PolicyDecision(PolicyDecisionAction.ALLOW, scope, reasonCode, null, null, true);
    }

    public static PolicyDecision deny(PolicyScope scope, String reasonCode, String safeMessage) {
        return new PolicyDecision(PolicyDecisionAction.DENY, scope, reasonCode, safeMessage, null, false);
    }

    public static PolicyDecision requireApproval(PolicyScope scope, String reasonCode) {
        return new PolicyDecision(PolicyDecisionAction.REQUIRE_APPROVAL, scope, reasonCode, null, null, false);
    }

    public static PolicyDecision escalate(PolicyScope scope, String reasonCode, String safeMessage) {
        return new PolicyDecision(PolicyDecisionAction.ESCALATE, scope, reasonCode, safeMessage, null, false);
    }

    public static PolicyDecision redact(PolicyScope scope, String reasonCode, String redactedText) {
        return new PolicyDecision(PolicyDecisionAction.REDACT, scope, reasonCode, null, redactedText, false);
    }

    public static PolicyDecision blockAndRespond(PolicyScope scope, String reasonCode, String safeMessage) {
        return new PolicyDecision(PolicyDecisionAction.BLOCK_AND_RESPOND, scope, reasonCode, safeMessage, null, false);
    }

    public boolean isAllow() {
        return action == PolicyDecisionAction.ALLOW;
    }
}
