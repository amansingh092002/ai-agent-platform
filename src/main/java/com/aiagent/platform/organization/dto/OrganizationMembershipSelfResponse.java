package com.aiagent.platform.organization.dto;

import java.util.List;
import java.util.UUID;

/**
 * The caller's own membership and resolved permission set for one organization (Phase R1 --
 * Client/Admin UI separation). Added because no existing endpoint lets the frontend learn its own
 * {@code numericId} (the JWT only carries the auth-identity {@code UUID}, a different id space --
 * see {@code User.numericId}'s Javadoc) or its resolved permission codes, both of which are
 * required to derive a safe UI mode from real backend authorization data rather than a client-side
 * guess. {@code permissions} is the same set {@code OrganizationMembershipService.requirePermission}
 * already checks against -- never a parallel authorization concept, and never itself authoritative:
 * every underlying action remains independently enforced server-side regardless of what the
 * frontend does with this list.
 */
public record OrganizationMembershipSelfResponse(
        UUID organizationId,
        Long userId,
        UUID roleId,
        String roleName,
        List<String> permissions) {
}
