package com.aiagent.platform.organization.dto;

import java.util.UUID;

/**
 * One of the four seeded system roles (organization_id IS NULL) -- see {@code
 * V2__seed_system_roles_and_permissions.sql}. Added because no roles-listing endpoint existed
 * anywhere in this API: a role's UUID could previously only be discovered by finding an existing
 * member who already held it (see {@code frontend/src/utils/roles.ts}'s prior workaround), which
 * made assigning MEMBER or VIEWER to a brand-new organization's first invited member impossible
 * without manually looking up a UUID in the database. Role names are not sensitive -- every
 * member's {@code roleName} is already visible to any active member via {@code listMembers} --
 * so this is returned unconditionally; the actual escalation protection (a non-OWNER can never
 * assign OWNER) remains enforced only where it already was, in {@code
 * OrganizationService#addMember}/{@code #updateMemberRole}.
 */
public record SystemRoleResponse(UUID id, String name) {
}
