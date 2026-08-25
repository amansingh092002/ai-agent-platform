import { apiClient } from './client'
import type { AgentToolResponse, AvailableToolResponse, PatchAgentToolRequest, UpdateAgentToolsRequest } from '../types/tool'

/** Mirrors AgentToolController exactly. */
export const toolsApi = {
  listConfigured: (organizationId: string, agentId: string) =>
    apiClient.get<AgentToolResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/tools`).then((r) => r.data),

  listAvailable: (organizationId: string, agentId: string) =>
    apiClient
      .get<AvailableToolResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/available-tools`)
      .then((r) => r.data),

  replace: (organizationId: string, agentId: string, request: UpdateAgentToolsRequest) =>
    apiClient
      .put<AgentToolResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/tools`, request)
      .then((r) => r.data),

  patch: (organizationId: string, agentId: string, toolName: string, request: PatchAgentToolRequest) =>
    apiClient
      .patch<AgentToolResponse>(`/api/organizations/${organizationId}/agents/${agentId}/tools/${toolName}`, request)
      .then((r) => r.data),
}
