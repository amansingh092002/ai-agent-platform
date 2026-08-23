package com.aiagent.platform.auth;

public class DuplicateUsernameException extends RuntimeException {

    public DuplicateUsernameException() {
        super("Username is already taken");
    }
}
