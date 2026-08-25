import { apiClient } from './client'
import type { ConnectWhatsAppRequest, SetWhatsAppDefaultAgentRequest, WhatsAppConnectionResponse } from '../types/whatsapp'

/** Mirrors WhatsAppConnectionController exactly -- the inbound message webhook itself is never called from the frontend (Meta calls it directly). */
export const whatsappApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<WhatsAppConnectionResponse>(`/api/organizations/${organizationId}/whatsapp`).then((r) => r.data),

  connect: (organizationId: string, request: ConnectWhatsAppRequest) =>
    apiClient.post<void>(`/api/organizations/${organizationId}/whatsapp/connect`, request).then((r) => r.data),

  setDefaultAgent: (organizationId: string, request: SetWhatsAppDefaultAgentRequest) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/whatsapp/default-agent`, request).then((r) => r.data),

  disconnect: (organizationId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/whatsapp`).then((r) => r.data),
}
