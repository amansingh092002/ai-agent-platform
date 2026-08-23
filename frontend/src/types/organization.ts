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
