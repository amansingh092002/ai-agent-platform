import { apiClient } from './client'
import type { PageResponse } from '../types/common'
import type {
  AgentVoiceConfigResponse,
  CallNowRequest,
  ConnectVoiceRequest,
  OutboundCallScheduleResponse,
  ScheduleOutboundCallRequest,
  SetVoiceDefaultAgentRequest,
  SetVoiceTransferNumberRequest,
  UpdateAgentVoiceConfigRequest,
  VoiceConnectionResponse,
  VoiceSessionResponse,
} from '../types/voice'

/** Mirrors VoiceConnectionController exactly -- the platform's own Twilio account is a single, shared, environment-configured credential, never per-organization (see the backend's OrganizationVoiceConnection Javadoc). */
export const voiceApi = {
  getStatus: (organizationId: string) =>
    apiClient.get<VoiceConnectionResponse>(`/api/organizations/${organizationId}/voice`).then((r) => r.data),

  connect: (organizationId: string, request: ConnectVoiceRequest) =>
    apiClient.post<void>(`/api/organizations/${organizationId}/voice/connect`, request).then((r) => r.data),

  setDefaultAgent: (organizationId: string, request: SetVoiceDefaultAgentRequest) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/voice/default-agent`, request).then((r) => r.data),

  setTransferNumber: (organizationId: string, request: SetVoiceTransferNumberRequest) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/voice/transfer-number`, request).then((r) => r.data),

  disconnect: (organizationId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/voice`).then((r) => r.data),

  getAgentConfig: (organizationId: string, agentId: string) =>
    apiClient
      .get<AgentVoiceConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/voice-config`)
      .then((r) => r.data),

  updateAgentConfig: (organizationId: string, agentId: string, request: UpdateAgentVoiceConfigRequest) =>
    apiClient
      .put<AgentVoiceConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/voice-config`, request)
      .then((r) => r.data),

  listSessions: (organizationId: string, page: number, size = 20) =>
    apiClient
      .get<PageResponse<VoiceSessionResponse>>(`/api/organizations/${organizationId}/voice/sessions`, { params: { page, size } })
      .then((r) => r.data),

  listOutboundSchedules: (organizationId: string, page: number, size = 20) =>
    apiClient
      .get<PageResponse<OutboundCallScheduleResponse>>(`/api/organizations/${organizationId}/voice/outbound`, { params: { page, size } })
      .then((r) => r.data),

  scheduleCall: (organizationId: string, request: ScheduleOutboundCallRequest) =>
    apiClient
      .post<OutboundCallScheduleResponse>(`/api/organizations/${organizationId}/voice/outbound/schedule`, request)
      .then((r) => r.data),

  callNow: (organizationId: string, request: CallNowRequest) =>
    apiClient.post<OutboundCallScheduleResponse>(`/api/organizations/${organizationId}/voice/outbound/call-now`, request).then((r) => r.data),

  cancelSchedule: (organizationId: string, scheduleId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/voice/outbound/${scheduleId}`).then((r) => r.data),
}
