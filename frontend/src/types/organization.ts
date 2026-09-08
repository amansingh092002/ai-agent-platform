/** Mirrors com.aiagent.platform.organization.dto.* exactly. */

export interface OrganizationResponse {
  id: string
  name: string
  slug: string
  status: 'ACTIVE' | 'ARCHIVED'
  createdAt: string
  updatedAt: string
}

export interface CreateOrganizationRequest {
  name: string
}

export interface UpdateOrganizationRequest {
  name: string
}

export interface OrganizationMemberResponse {
  id: string
  organizationId: string
  userId: number
  roleId: string
  roleName: string
  status: 'INVITED' | 'ACTIVE' | 'SUSPENDED' | 'REMOVED'
  createdAt: string
  updatedAt: string
}

export interface AddMemberRequest {
  userId: number
  roleId: string
}

export interface UpdateMemberRoleRequest {
  roleId: string
}

/** The four seeded system roles (organization_id IS NULL) -- always available in every organization. */
export const SYSTEM_ROLE_NAMES = ['OWNER', 'ADMIN', 'MEMBER', 'VIEWER'] as const
export type SystemRoleName = (typeof SYSTEM_ROLE_NAMES)[number]

/** Mirrors OrganizationMembershipSelfResponse (Phase R1). `permissions` is the caller's own
 * resolved permission-code set for this organization -- the same list
 * OrganizationMembershipService.requirePermission checks against server-side. Never treat this as
 * authorization by itself: every action remains independently enforced by the backend. */
export interface OrganizationMembershipSelfResponse {
  organizationId: string
  userId: number
  roleId: string
  roleName: string
  permissions: string[]
}

/** Mirrors SystemRoleResponse -- one of the four seeded system roles, with the UUID needed to
 * actually assign it via AddMemberRequest/UpdateMemberRoleRequest. */
export interface SystemRoleResponse {
  id: string
  name: SystemRoleName
}

/** Mirrors MemberCandidateResponse -- resolves an email to the numeric id AddMemberRequest needs. */
export interface MemberCandidateResponse {
  userId: number
  username: string
  email: string
}
