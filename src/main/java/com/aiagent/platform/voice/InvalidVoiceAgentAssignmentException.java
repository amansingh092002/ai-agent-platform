package com.aiagent.platform.voice;

/** Thrown when an organization tries to set a voice connection's default agent, or an outbound call's agent, to an agent id that does not belong to that same organization -- never a cross-tenant assignment, checked server-side. */
public class InvalidVoiceAgentAssignmentException extends RuntimeException {
    public InvalidVoiceAgentAssignmentException() {
        super("The selected agent does not belong to this organization");
    }
}
