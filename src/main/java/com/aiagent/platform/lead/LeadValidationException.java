package com.aiagent.platform.lead;

/** Thrown by {@link LeadService#captureLead} for ordinary input problems (missing name, no contact method, malformed email/phone) -- always a safe, user-facing message; caught by {@code LeadCaptureTool} and turned into a {@code ToolExecutionOutcome} failure, never allowed to propagate as a crash. */
public class LeadValidationException extends RuntimeException {

    public LeadValidationException(String message) {
        super(message);
    }
}
