import { apiClient } from './client'
import type {
  CreateEvaluationCaseRequest,
  CreateEvaluationDatasetRequest,
  EvaluationCaseResponse,
  EvaluationDatasetResponse,
  EvaluationResultResponse,
  EvaluationRunResponse,
} from '../types/evaluation'

/** Mirrors EvaluationController exactly. */
export const evaluationsApi = {
  listDatasets: (organizationId: string) =>
    apiClient.get<EvaluationDatasetResponse[]>(`/api/organizations/${organizationId}/evaluations/datasets`).then((r) => r.data),

  createDataset: (organizationId: string, request: CreateEvaluationDatasetRequest) =>
    apiClient.post<EvaluationDatasetResponse>(`/api/organizations/${organizationId}/evaluations/datasets`, request).then((r) => r.data),

  getDataset: (organizationId: string, datasetId: string) =>
    apiClient.get<EvaluationDatasetResponse>(`/api/organizations/${organizationId}/evaluations/datasets/${datasetId}`).then((r) => r.data),

  listCases: (organizationId: string, datasetId: string) =>
    apiClient
      .get<EvaluationCaseResponse[]>(`/api/organizations/${organizationId}/evaluations/datasets/${datasetId}/cases`)
      .then((r) => r.data),

  addCase: (organizationId: string, datasetId: string, request: CreateEvaluationCaseRequest) =>
    apiClient
      .post<EvaluationCaseResponse>(`/api/organizations/${organizationId}/evaluations/datasets/${datasetId}/cases`, request)
      .then((r) => r.data),

  run: (organizationId: string, datasetId: string) =>
    apiClient
      .post<EvaluationRunResponse>(`/api/organizations/${organizationId}/evaluations/datasets/${datasetId}/run`)
      .then((r) => r.data),

  listRuns: (organizationId: string, datasetId: string) =>
    apiClient
      .get<EvaluationRunResponse[]>(`/api/organizations/${organizationId}/evaluations/datasets/${datasetId}/runs`)
      .then((r) => r.data),

  getRun: (organizationId: string, runId: string) =>
    apiClient.get<EvaluationRunResponse>(`/api/organizations/${organizationId}/evaluations/runs/${runId}`).then((r) => r.data),

  getResults: (organizationId: string, runId: string) =>
    apiClient
      .get<EvaluationResultResponse[]>(`/api/organizations/${organizationId}/evaluations/runs/${runId}/results`)
      .then((r) => r.data),

  getResult: (organizationId: string, runId: string, resultId: string) =>
    apiClient
      .get<EvaluationResultResponse>(`/api/organizations/${organizationId}/evaluations/runs/${runId}/results/${resultId}`)
      .then((r) => r.data),

  /** Section 18: re-executes ONE case (never the whole dataset) through the exact same dry-run path, tagged to a brand-new run/result. */
  replay: (organizationId: string, runId: string, resultId: string) =>
    apiClient
      .post<EvaluationResultResponse>(`/api/organizations/${organizationId}/evaluations/runs/${runId}/results/${resultId}/replay`)
      .then((r) => r.data),
}
