import { apiClient } from './client'
import type { AgentMemoryResponse } from '../types/memory'

/** Mirrors MemoryController exactly -- read + delete only, no direct editing (see the controller's own Javadoc). */
export const memoryApi = {
  list: (organizationId: string, agentId: string) =>
    apiClient.get<AgentMemoryResponse[]>(`/api/organizations/${organizationId}/agents/${agentId}/memories`).then((r) => r.data),

  delete: (organizationId: string, agentId: string, memoryId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/agents/${agentId}/memories/${memoryId}`).then((r) => r.data),
}
