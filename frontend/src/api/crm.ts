import { apiClient } from './client'
import type { ConnectHubSpotResponse, CrmConnectionResponse } from '../types/crm'

/** Mirrors CrmConnectionController exactly -- the OAuth callback itself is never called from the frontend (HubSpot redirects the browser to it directly). */
export const crmApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<CrmConnectionResponse>(`/api/organizations/${organizationId}/integrations/hubspot`).then((r) => r.data),

  connect: (organizationId: string) =>
    apiClient
      .get<ConnectHubSpotResponse>(`/api/organizations/${organizationId}/integrations/hubspot/connect`)
      .then((r) => r.data),

  disconnect: (organizationId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/integrations/hubspot`).then((r) => r.data),
}
