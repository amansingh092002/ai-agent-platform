import { apiClient } from './client'
import type {
  ModelRoutingConfigResponse,
  RouteExplanationRequest,
  RouteExplanationResponse,
  UpdateModelRoutingConfigRequest,
} from '../types/modelRouting'

/** Mirrors ModelRoutingController exactly (/api/organizations/{organizationId}/agents/{agentId}/model-routing/**). */
export const modelRoutingApi = {
  getConfig: (organizationId: string, agentId: string) =>
    apiClient
      .get<ModelRoutingConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/model-routing`)
      .then((r) => r.data),

  updateConfig: (organizationId: string, agentId: string, request: UpdateModelRoutingConfigRequest) =>
    apiClient
      .put<ModelRoutingConfigResponse>(`/api/organizations/${organizationId}/agents/${agentId}/model-routing`, request)
      .then((r) => r.data),

  explainRoute: (organizationId: string, agentId: string, request: RouteExplanationRequest) =>
    apiClient
      .post<RouteExplanationResponse>(`/api/organizations/${organizationId}/agents/${agentId}/model-routing/explain`, request)
      .then((r) => r.data),
}
