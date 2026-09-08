/** Mirrors com.aiagent.platform.evaluation.dto.* exactly. */

export type EvaluationRunStatus = 'RUNNING' | 'COMPLETED' | 'FAILED'
export type EvaluationResultStatus = 'PASS' | 'FAIL' | 'ERROR'

/** Phase Q1.1: which execution path a case runs through -- see backend EvaluationCaseType. */
export type EvaluationCaseType = 'CHAT' | 'JOURNEY'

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
  expectedModelTier: string | null
  caseType: EvaluationCaseType
  journeyId: string | null
  triggerType: string | null
  testCustomerId: string | null
  simulateCustomerReply: boolean
  maxJourneySteps: number
  expectedJourneyStarted: boolean | null
  expectedJourneyStatus: string | null
  expectedStage: string | null
  expectedStepOrder: number | null
  expectedSelectedChannel: string | null
  expectedConditionResult: boolean | null
  expectedSkippedReason: string | null
  expectedNextStepOrder: number | null
  expectedJourneyOutcome: string | null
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
  expectedModelTier?: string | null
  caseType?: EvaluationCaseType | null
  journeyId?: string | null
  triggerType?: string | null
  testCustomerId?: string | null
  simulateCustomerReply?: boolean
  maxJourneySteps?: number | null
  expectedJourneyStarted?: boolean | null
  expectedJourneyStatus?: string | null
  expectedStage?: string | null
  expectedStepOrder?: number | null
  expectedSelectedChannel?: string | null
  expectedConditionResult?: boolean | null
  expectedSkippedReason?: string | null
  expectedNextStepOrder?: number | null
  expectedJourneyOutcome?: string | null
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
  runId: string
  caseId: string
  traceId: string | null
  journeyExecutionId: string | null
  status: EvaluationResultStatus
  score: string | null
  latencyMs: number | null
  totalTokens: number | null
  estimatedCostUsd: string | null
  failureReason: string | null
}
