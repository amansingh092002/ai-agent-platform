package com.aiagent.platform.guardrail;

/**
 * Which layer of the precedence chain produced a {@link PolicyDecision} -- see {@link
 * GuardrailEngine}'s Javadoc for the full precedence order. Surfaced back to the frontend (see
 * the "effective policy" indicator requirement) so an operator can see WHY a request was
 * decided the way it was, without exposing internal reason codes as the only explanation.
 */
public enum PolicyScope {
    PLATFORM,
    ORGANIZATION,
    AGENT,
    TOOL,
    CHANNEL
}
