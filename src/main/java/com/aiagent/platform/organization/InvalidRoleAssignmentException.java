package com.aiagent.platform.organization;

import java.util.UUID;

/**
 * Thrown when a {@link com.aiagent.platform.rbac.Role} is assigned to an
 * {@link OrganizationMember} but the role belongs to a different organization and is not
 * a system role. Enforces: {@code role.organizationId == member.organizationId OR role.organizationId IS NULL}.
 */
public class InvalidRoleAssignmentException extends RuntimeException {

    public InvalidRoleAssignmentException(UUID organizationId, UUID roleId) {
        super("Role " + roleId + " cannot be assigned within organization " + organizationId
                + ": the role belongs to a different organization");
    }
}
