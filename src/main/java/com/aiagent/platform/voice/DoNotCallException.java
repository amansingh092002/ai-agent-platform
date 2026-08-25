package com.aiagent.platform.voice;

/** Thrown when an outbound call is attempted (scheduled or immediate) against a phone number this organization has already recorded a do-not-call entry for -- never overridden, per the phase's explicit "do not attempt to override the opt-out" requirement. */
public class DoNotCallException extends RuntimeException {
    public DoNotCallException() {
        super("This phone number has opted out of calls from this organization");
    }
}
