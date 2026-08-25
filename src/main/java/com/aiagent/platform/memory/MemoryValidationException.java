package com.aiagent.platform.memory;

/** A save/delete request failed basic validation (blank key/value, value too long, etc.) -- always a safe, user-facing message, never an internal detail. */
public class MemoryValidationException extends RuntimeException {

    public MemoryValidationException(String message) {
        super(message);
    }
}
