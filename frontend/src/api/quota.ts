import { apiClient } from './client'
import type { QuotaResponse, UpdateQuotaRequest } from '../types/quota'

/** Mirrors QuotaController exactly (/api/organizations/{organizationId}/quota). */
export const quotaApi = {
  get: (organizationId: string) =>
    apiClient.get<QuotaResponse>(`/api/organizations/${organizationId}/quota`).then((r) => r.data),

  update: (organizationId: string, request: UpdateQuotaRequest) =>
    apiClient.patch<QuotaResponse>(`/api/organizations/${organizationId}/quota`, request).then((r) => r.data),
}
