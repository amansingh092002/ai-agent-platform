import { apiClient } from './client'
import type { UpdateWidgetConfigRequest, WidgetConfigResponse } from '../types/widget'

/** Mirrors WidgetController exactly (/api/organizations/{organizationId}/agents/{agentId}/widget). */
export const widgetApi = {
  get: (organizationId: string, agentId: string) =>
    apiClient
      .get<WidgetConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/widget`)
      .then((r) => r.data),

  update: (organizationId: string, agentId: string, request: UpdateWidgetConfigRequest) =>
    apiClient
      .patch<WidgetConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/widget`, request)
      .then((r) => r.data),

  enable: (organizationId: string, agentId: string) =>
    apiClient
      .post<WidgetConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/widget/enable`)
      .then((r) => r.data),

  disable: (organizationId: string, agentId: string) =>
    apiClient
      .post<WidgetConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/widget/disable`)
      .then((r) => r.data),
}
