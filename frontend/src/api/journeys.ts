import { apiClient } from './client'
import type {
  CreateJourneyRequest,
  JourneyActionAttemptResponse,
  JourneyConditionEvaluationResponse,
  JourneyExecutionResponse,
  JourneyResponse,
  UpdateJourneyRequest,
} from '../types/journey'

/** Mirrors CustomerJourneyController exactly (/api/organizations/{organizationId}/journeys/**). */
export const journeysApi = {
  list: (organizationId: string) => apiClient.get<JourneyResponse[]>(`/api/organizations/${organizationId}/journeys`).then((r) => r.data),

  get: (organizationId: string, journeyId: string) =>
    apiClient.get<JourneyResponse>(`/api/organizations/${organizationId}/journeys/${journeyId}`).then((r) => r.data),

  create: (organizationId: string, request: CreateJourneyRequest) =>
    apiClient.post<JourneyResponse>(`/api/organizations/${organizationId}/journeys`, request).then((r) => r.data),

  update: (organizationId: string, journeyId: string, request: UpdateJourneyRequest) =>
    apiClient.put<JourneyResponse>(`/api/organizations/${organizationId}/journeys/${journeyId}`, request).then((r) => r.data),

  setEnabled: (organizationId: string, journeyId: string, enabled: boolean) =>
    apiClient.put<void>(`/api/organizations/${organizationId}/journeys/${journeyId}/enabled`, { enabled }).then((r) => r.data),

  listExecutions: (organizationId: string, limit = 50) =>
    apiClient
      .get<JourneyExecutionResponse[]>(`/api/organizations/${organizationId}/journeys/executions`, { params: { limit } })
      .then((r) => r.data),

  getExecution: (organizationId: string, executionId: string) =>
    apiClient.get<JourneyExecutionResponse>(`/api/organizations/${organizationId}/journeys/executions/${executionId}`).then((r) => r.data),

  listActionAttempts: (organizationId: string, executionId: string) =>
    apiClient
      .get<JourneyActionAttemptResponse[]>(`/api/organizations/${organizationId}/journeys/executions/${executionId}/attempts`)
      .then((r) => r.data),

  listConditionEvaluations: (organizationId: string, executionId: string) =>
    apiClient
      .get<JourneyConditionEvaluationResponse[]>(`/api/organizations/${organizationId}/journeys/executions/${executionId}/condition-evaluations`)
      .then((r) => r.data),

  cancelExecution: (organizationId: string, executionId: string) =>
    apiClient.delete<void>(`/api/organizations/${organizationId}/journeys/executions/${executionId}`).then((r) => r.data),
}
