package com.aiagent.platform.organization;

/**
 * Thrown for any tenant-scoped lookup that fails: the organization/membership doesn't exist,
 * OR the caller isn't an active member of it. Deliberately generic and indistinguishable
 * between those two cases -- confirming "it exists but you can't see it" would itself leak
 * information to a caller probing organization IDs they don't belong to.
 */
public class OrganizationNotFoundException extends RuntimeException {

    public OrganizationNotFoundException() {
        super("Organization not found");
    }
}
