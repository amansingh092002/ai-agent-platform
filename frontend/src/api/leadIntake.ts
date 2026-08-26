import { apiClient } from './client'
import type { LeadIntakeKeyResponse, LeadIntakeStatusResponse } from '../types/leadIntake'

/** Mirrors LeadIntakeManagementController exactly (/api/organizations/{organizationId}/lead-intake) -- the public intake endpoint itself is never called from the dashboard (external platforms call it directly with the issued key). */
export const leadIntakeApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<LeadIntakeStatusResponse>(`/api/organizations/${organizationId}/lead-intake`).then((r) => r.data),

  enable: (organizationId: string, defaultAgentId: string) =>
    apiClient.post<LeadIntakeKeyResponse>(`/api/organizations/${organizationId}/lead-intake`, { defaultAgentId }).then((r) => r.data),

  disable: (organizationId: string) => apiClient.delete<void>(`/api/organizations/${organizationId}/lead-intake`).then((r) => r.data),
}
