import { apiClient } from './client'
import type { AgentTraceDetailResponse, AgentTraceSummaryResponse, TraceReplayResponse } from '../types/trace'

/** Mirrors TraceController exactly. */
export const tracesApi = {
  list: (organizationId: string, agentId?: string) =>
    apiClient
      .get<AgentTraceSummaryResponse[]>(`/api/organizations/${organizationId}/traces`, { params: agentId ? { agentId } : undefined })
      .then((r) => r.data),

  get: (organizationId: string, traceId: string) =>
    apiClient.get<AgentTraceDetailResponse>(`/api/organizations/${organizationId}/traces/${traceId}`).then((r) => r.data),

  replay: (organizationId: string, traceId: string) =>
    apiClient.post<TraceReplayResponse>(`/api/organizations/${organizationId}/traces/${traceId}/replay`).then((r) => r.data),
}
