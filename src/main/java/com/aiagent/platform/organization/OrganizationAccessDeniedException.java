package com.aiagent.platform.organization;

/** Thrown when the caller IS an active member of the organization but lacks the role/permission required for the action. */
public class OrganizationAccessDeniedException extends RuntimeException {

    public OrganizationAccessDeniedException() {
        super("You do not have permission to perform this action");
    }
}
