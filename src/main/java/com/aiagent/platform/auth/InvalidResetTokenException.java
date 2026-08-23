package com.aiagent.platform.auth;

/** Deliberately generic: never reveals whether a reset token was unknown, expired, or already used. */
public class InvalidResetTokenException extends RuntimeException {

    public InvalidResetTokenException() {
        super("Invalid or expired password reset token");
    }
}
