import { apiClient } from './client'
import type { InitiateInstagramConnectionResponse, InstagramConnectionResponse, SetInstagramDefaultAgentRequest } from '../types/instagram'

/** Mirrors InstagramConnectionController exactly -- the inbound webhook and the OAuth callback are never called from the frontend (Meta calls/redirects to them directly). */
export const instagramApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<InstagramConnectionResponse>(`/api/organizations/${organizationId}/instagram`).then((r) => r.data),

  connect: (organizationId: string) =>
    apiClient.post<InitiateInstagramConnectionResponse>(`/api/organizations/${organizationId}/instagram/connect`).then((r) => r.data),

  setDefaultAgent: (organizationId: string, request: SetInstagramDefaultAgentRequest) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/instagram/default-agent`, request).then((r) => r.data),

  disconnect: (organizationId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/instagram`).then((r) => r.data),
}
