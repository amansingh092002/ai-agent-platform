package com.aiagent.platform.email;

/** A send-email request failed basic validation (invalid recipient, oversized subject/body, etc.) -- always a safe, user-facing message, never an internal detail. */
public class EmailValidationException extends RuntimeException {

    public EmailValidationException(String message) {
        super(message);
    }
}
