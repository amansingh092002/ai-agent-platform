import { apiClient } from './client'
import type { ApprovalActionResponse, ApprovalDetailResponse, ApprovalStatus, ApprovalSummaryResponse, RejectApprovalRequest } from '../types/approval'

/** Mirrors ApprovalController exactly. */
export const approvalsApi = {
  list: (organizationId: string, status?: ApprovalStatus) =>
    apiClient
      .get<ApprovalSummaryResponse[]>(`/api/organizations/${organizationId}/approvals`, { params: status ? { status } : undefined })
      .then((r) => r.data),

  get: (organizationId: string, approvalId: string) =>
    apiClient.get<ApprovalDetailResponse>(`/api/organizations/${organizationId}/approvals/${approvalId}`).then((r) => r.data),

  approve: (organizationId: string, approvalId: string) =>
    apiClient
      .post<ApprovalActionResponse>(`/api/organizations/${organizationId}/approvals/${approvalId}/approve`)
      .then((r) => r.data),

  reject: (organizationId: string, approvalId: string, request: RejectApprovalRequest) =>
    apiClient
      .post<ApprovalActionResponse>(`/api/organizations/${organizationId}/approvals/${approvalId}/reject`, request)
      .then((r) => r.data),
}
