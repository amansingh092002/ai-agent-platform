import { apiClient } from './client'
import type { ClientDetailResponse, ClientSummaryResponse, CreateClientRequest } from '../types/admin'

/** Mirrors AdminClientController's endpoints exactly (/api/admin/clients/**). Every call requires
 * platformRole == ADMIN server-side -- a CLIENT calling these gets a 403 regardless of whether
 * the frontend ever renders a link to them. */
export const adminApi = {
  createClient: (request: CreateClientRequest) =>
    apiClient.post<ClientSummaryResponse>('/api/admin/clients', request).then((r) => r.data),

  listClients: () => apiClient.get<ClientSummaryResponse[]>('/api/admin/clients').then((r) => r.data),

  getClientDetail: (organizationId: string) =>
    apiClient.get<ClientDetailResponse>(`/api/admin/clients/${organizationId}`).then((r) => r.data),
}
