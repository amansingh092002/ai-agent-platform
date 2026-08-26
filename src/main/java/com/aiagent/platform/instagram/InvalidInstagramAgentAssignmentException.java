package com.aiagent.platform.instagram;

/** Thrown when a caller attempts to assign a default agent that does not belong to the same organization as the Instagram connection -- mirrors {@code InvalidWhatsAppAgentAssignmentException} exactly. */
public class InvalidInstagramAgentAssignmentException extends RuntimeException {

    public InvalidInstagramAgentAssignmentException() {
        super("The selected agent does not belong to this organization");
    }
}
