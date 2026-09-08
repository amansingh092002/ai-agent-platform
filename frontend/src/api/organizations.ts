import { apiClient } from './client'
import type {
  AddMemberRequest,
  CreateOrganizationRequest,
  MemberCandidateResponse,
  OrganizationMemberResponse,
  OrganizationMembershipSelfResponse,
  OrganizationResponse,
  SystemRoleResponse,
  UpdateMemberRoleRequest,
  UpdateOrganizationRequest,
} from '../types/organization'

/** Mirrors OrganizationController's endpoints exactly (/api/organizations/**). */
export const organizationsApi = {
  create: (request: CreateOrganizationRequest) =>
    apiClient.post<OrganizationResponse>('/api/organizations', request).then((r) => r.data),

  listMine: () => apiClient.get<OrganizationResponse[]>('/api/organizations').then((r) => r.data),

  get: (organizationId: string) =>
    apiClient.get<OrganizationResponse>(`/api/organizations/${organizationId}`).then((r) => r.data),

  update: (organizationId: string, request: UpdateOrganizationRequest) =>
    apiClient.patch<OrganizationResponse>(`/api/organizations/${organizationId}`, request).then((r) => r.data),

  archive: (organizationId: string) => apiClient.delete<void>(`/api/organizations/${organizationId}`).then(() => undefined),

  listMembers: (organizationId: string) =>
    apiClient.get<OrganizationMemberResponse[]>(`/api/organizations/${organizationId}/members`).then((r) => r.data),

  getMyMembership: (organizationId: string) =>
    apiClient
      .get<OrganizationMembershipSelfResponse>(`/api/organizations/${organizationId}/members/me`)
      .then((r) => r.data),

  listAssignableRoles: (organizationId: string) =>
    apiClient.get<SystemRoleResponse[]>(`/api/organizations/${organizationId}/roles`).then((r) => r.data),

  findMemberCandidateByEmail: (organizationId: string, email: string) =>
    apiClient
      .get<MemberCandidateResponse>(`/api/organizations/${organizationId}/members/lookup`, { params: { email } })
      .then((r) => r.data),

  addMember: (organizationId: string, request: AddMemberRequest) =>
    apiClient
      .post<OrganizationMemberResponse>(`/api/organizations/${organizationId}/members`, request)
      .then((r) => r.data),

  updateMemberRole: (organizationId: string, memberId: string, request: UpdateMemberRoleRequest) =>
    apiClient
      .patch<OrganizationMemberResponse>(`/api/organizations/${organizationId}/members/${memberId}/role`, request)
      .then((r) => r.data),

  removeMember: (organizationId: string, memberId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/members/${memberId}`).then(() => undefined),
}
