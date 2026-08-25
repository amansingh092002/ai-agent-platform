package com.aiagent.platform.whatsapp;

/** Thrown when an organization tries to set a WhatsApp connection's default agent to an agent id that does not belong to that same organization -- never a cross-tenant assignment, checked server-side (see {@code WhatsAppConnectionService#setDefaultAgent}). */
public class InvalidWhatsAppAgentAssignmentException extends RuntimeException {
    public InvalidWhatsAppAgentAssignmentException() {
        super("The selected agent does not belong to this organization");
    }
}
