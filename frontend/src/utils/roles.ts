import type { OrganizationMemberResponse } from '../types/organization'

export interface KnownRole {
  roleId: string
  roleName: string
}

/**
 * The backend has no roles-listing endpoint, so a role's UUID can only be discovered from a
 * member who already holds it. This collects every distinct role currently visible in an
 * organization's member list -- covers the common case once more than one role is in use (every
 * org has at least an OWNER from creation). Callers must still offer a manual "custom role id"
 * fallback for a role that has never been assigned yet in this organization.
 */
export function collectKnownRoles(members: OrganizationMemberResponse[]): KnownRole[] {
  const seen = new Map<string, KnownRole>()
  for (const member of members) {
    if (!seen.has(member.roleId)) {
      seen.set(member.roleId, { roleId: member.roleId, roleName: member.roleName })
    }
  }
  return Array.from(seen.values()).sort((a, b) => a.roleName.localeCompare(b.roleName))
}

export const CUSTOM_ROLE_OPTION = '__custom__'
