/** Mirrors com.aiagent.platform.evaluation.dto.* exactly. */

export type EvaluationRunStatus = 'RUNNING' | 'COMPLETED' | 'FAILED'
export type EvaluationResultStatus = 'PASS' | 'FAIL' | 'ERROR'

export interface EvaluationDatasetResponse {
  id: string
  agentId: string
  name: string
  description: string | null
  createdAt: string
}

export interface CreateEvaluationDatasetRequest {
  agentId: string
  name: string
  description?: string | null
}

export interface EvaluationCaseResponse {
  id: string
  input: string
  expectedTool: string | null
  forbidTool: string | null
  expectedAnswerHints: string | null
  forbiddenAnswerHints: string | null
  maxLatencyMs: number | null
  maxTotalTokens: number | null
  maxEstimatedCostUsd: string | null
  requireApproval: boolean
  enabled: boolean
}

export interface CreateEvaluationCaseRequest {
  input: string
  expectedTool?: string | null
  forbidTool?: string | null
  expectedAnswerHints?: string | null
  forbiddenAnswerHints?: string | null
  maxLatencyMs?: number | null
  maxTotalTokens?: number | null
  maxEstimatedCostUsd?: string | null
  requireApproval: boolean
}

export interface EvaluationRunResponse {
  id: string
  datasetId: string
  agentId: string
  status: EvaluationRunStatus
  startedAt: string
  completedAt: string | null
  totalCases: number
  passed: number
  failed: number
  errored: number
}

export interface EvaluationResultResponse {
  id: string
  caseId: string
  traceId: string | null
  status: EvaluationResultStatus
  score: string | null
  latencyMs: number | null
  totalTokens: number | null
  estimatedCostUsd: string | null
  failureReason: string | null
}
