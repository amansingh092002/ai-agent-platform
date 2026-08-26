package com.aiagent.platform.journey;

/** Backend-side journey validation failure (section 45's "backend must validate" requirement) -- the frontend's own validation warnings (section 45) are advisory only; this is authoritative. */
public class InvalidJourneyDefinitionException extends RuntimeException {

    public InvalidJourneyDefinitionException(String message) {
        super(message);
    }
}
