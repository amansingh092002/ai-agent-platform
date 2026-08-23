package com.aiagent.platform.auth;

/** Deliberately generic: never reveals whether a refresh token was unknown, expired, or revoked. */
public class InvalidRefreshTokenException extends RuntimeException {

    public InvalidRefreshTokenException() {
        super("Invalid or expired refresh token");
    }
}
