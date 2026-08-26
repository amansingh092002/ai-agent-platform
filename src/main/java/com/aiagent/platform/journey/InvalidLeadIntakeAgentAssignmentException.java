package com.aiagent.platform.journey;

/** Mirrors {@code InvalidInstagramAgentAssignmentException}/{@code InvalidWhatsAppAgentAssignmentException} exactly -- the default agent for lead intake must belong to the same organization, validated server-side, never trusting the caller's claim. */
public class InvalidLeadIntakeAgentAssignmentException extends RuntimeException {

    public InvalidLeadIntakeAgentAssignmentException() {
        super("The default agent must belong to the same organization");
    }
}
