package com.aiagent.platform.auth;

/** Deliberately generic: never reveals whether the username/email exists or the password was wrong. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid username or password");
    }
}
