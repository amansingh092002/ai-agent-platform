import { apiClient } from './client'
import type { PageResponse } from '../types/common'
import type {
  AgentBreakdownResponse,
  AnalyticsRangeFilters,
  ChannelBreakdownResponse,
  CostAnalyticsResponse,
  FunnelResponse,
  OutcomeEventResponse,
  OutcomeSummaryResponse,
  OutcomeValueConfigResponse,
  PolicyInteractionResponse,
  UpdateOutcomeValueConfigRequest,
} from '../types/analytics'

/** Mirrors AnalyticsController exactly (/api/organizations/{organizationId}/analytics/**). */
export const analyticsApi = {
  getSummary: (organizationId: string, filters: AnalyticsRangeFilters) =>
    apiClient
      .get<OutcomeSummaryResponse>(`/api/organizations/${organizationId}/analytics/outcomes`, { params: filters })
      .then((r) => r.data),

  getFunnel: (organizationId: string, filters: AnalyticsRangeFilters) =>
    apiClient
      .get<FunnelResponse>(`/api/organizations/${organizationId}/analytics/funnel`, { params: filters })
      .then((r) => r.data),

  getChannels: (organizationId: string, filters: Omit<AnalyticsRangeFilters, 'channel'>) =>
    apiClient
      .get<ChannelBreakdownResponse[]>(`/api/organizations/${organizationId}/analytics/channels`, { params: filters })
      .then((r) => r.data),

  getAgents: (organizationId: string, filters: Omit<AnalyticsRangeFilters, 'agentId'>) =>
    apiClient
      .get<AgentBreakdownResponse[]>(`/api/organizations/${organizationId}/analytics/agents`, { params: filters })
      .then((r) => r.data),

  getCost: (organizationId: string, filters: Omit<AnalyticsRangeFilters, 'channel'>) =>
    apiClient
      .get<CostAnalyticsResponse>(`/api/organizations/${organizationId}/analytics/cost`, { params: filters })
      .then((r) => r.data),

  getPolicyInteractions: (organizationId: string, filters: Omit<AnalyticsRangeFilters, 'channel'>) =>
    apiClient
      .get<PolicyInteractionResponse>(`/api/organizations/${organizationId}/analytics/guardrails`, { params: filters })
      .then((r) => r.data),

  searchOutcomeEvents: (
    organizationId: string,
    outcomeType: string,
    filters: AnalyticsRangeFilters & { outcomeStatus?: string; page?: number; size?: number },
  ) =>
    apiClient
      .get<PageResponse<OutcomeEventResponse>>(`/api/organizations/${organizationId}/analytics/outcomes/${outcomeType}`, { params: filters })
      .then((r) => r.data),

  getValueConfig: (organizationId: string) =>
    apiClient
      .get<OutcomeValueConfigResponse>(`/api/organizations/${organizationId}/analytics/value-config`)
      .then((r) => r.data),

  updateValueConfig: (organizationId: string, request: UpdateOutcomeValueConfigRequest) =>
    apiClient
      .put<OutcomeValueConfigResponse>(`/api/organizations/${organizationId}/analytics/value-config`, request)
      .then((r) => r.data),
}
