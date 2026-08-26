package com.aiagent.platform.journey;

/** Thrown for a missing/unknown/disabled lead intake API key -- deliberately reveals nothing about WHY (unknown vs. disabled vs. wrong organization), matching every other credential-verification exception in this codebase. */
public class InvalidLeadIntakeCredentialException extends RuntimeException {

    public InvalidLeadIntakeCredentialException() {
        super("Invalid or disabled lead intake credential");
    }
}
