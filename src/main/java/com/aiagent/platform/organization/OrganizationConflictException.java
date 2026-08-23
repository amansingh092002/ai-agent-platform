package com.aiagent.platform.organization;

/** Thrown when a request conflicts with the organization's current state (duplicate membership, last owner, archived). */
public class OrganizationConflictException extends RuntimeException {

    public OrganizationConflictException(String message) {
        super(message);
    }
}
