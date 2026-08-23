import { apiClient } from './client'
import type {
  AgentResponse,
  AgentStatsResponse,
  AgentStatus,
  CreateAgentRequest,
  EmbedConfigResponse,
  UpdateAgentRequest,
  UpdateAgentStatusRequest,
} from '../types/agent'

/** Mirrors AgentController + AgentStatsController exactly (/api/organizations/{organizationId}/agents/**). */
export const agentsApi = {
  list: (organizationId: string, status?: AgentStatus) =>
    apiClient
      .get<AgentResponse[]>(`/api/organizations/${organizationId}/agents`, { params: status ? { status } : undefined })
      .then((r) => r.data),

  get: (organizationId: string, agentId: string) =>
    apiClient.get<AgentResponse>(`/api/organizations/${organizationId}/agents/${agentId}`).then((r) => r.data),

  create: (organizationId: string, request: CreateAgentRequest) =>
    apiClient.post<AgentResponse>(`/api/organizations/${organizationId}/agents`, request).then((r) => r.data),

  update: (organizationId: string, agentId: string, request: UpdateAgentRequest) =>
    apiClient.patch<AgentResponse>(`/api/organizations/${organizationId}/agents/${agentId}`, request).then((r) => r.data),

  updateStatus: (organizationId: string, agentId: string, request: UpdateAgentStatusRequest) =>
    apiClient
      .patch<AgentResponse>(`/api/organizations/${organizationId}/agents/${agentId}/status`, request)
      .then((r) => r.data),

  archive: (organizationId: string, agentId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/agents/${agentId}`).then(() => undefined),

  stats: (organizationId: string, agentId: string) =>
    apiClient
      .get<AgentStatsResponse>(`/api/organizations/${organizationId}/agents/${agentId}/stats`)
      .then((r) => r.data),

  embedConfig: (organizationId: string, agentId: string) =>
    apiClient
      .get<EmbedConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/embed-config`)
      .then((r) => r.data),
}
