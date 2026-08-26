package com.aiagent.platform.guardrail;

/**
 * The complete, closed set of outcomes {@link GuardrailEngine} can decide -- never hardcoded
 * per-feature (see the phase's own "do not hardcode these outcomes in every feature"
 * requirement). Not every check produces every action (e.g. a tool-execution check never
 * produces {@link #REDACT}); each {@link GuardrailEngine} method's Javadoc documents which
 * subset it actually returns.
 */
public enum PolicyDecisionAction {
    /** Proceed unchanged. */
    ALLOW,
    /** Never executes/never sent -- the caller substitutes a safe outcome instead. */
    DENY,
    /** Routes through the EXISTING {@code ApprovalService} pause-then-resume flow -- never a second approval mechanism. */
    REQUIRE_APPROVAL,
    /** Routes through the EXISTING human handoff mechanism (voice transfer / a safe "a human will follow up" message) -- never a second handoff implementation. */
    ESCALATE,
    /** The content is modified (see {@link PolicyDecision#redactedText()}) rather than blocked outright. */
    REDACT,
    /** The original content/action is replaced entirely by {@link PolicyDecision#safeMessage()}. */
    BLOCK_AND_RESPOND
}
