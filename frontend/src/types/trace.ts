/** Mirrors com.aiagent.platform.trace.dto.* / AgentTraceStatus / TraceStepType exactly. */

export type TraceStatus = 'RUNNING' | 'COMPLETED' | 'FAILED' | 'APPROVAL_PAUSED' | 'CANCELED'
export type TraceExecutionType = 'CHAT' | 'VOICE_TURN' | 'EVALUATION' | 'REPLAY'
export type TraceChannel = 'WEB' | 'WHATSAPP' | 'VOICE'
export type TraceStepType =
  | 'REQUEST'
  | 'MEMORY_RETRIEVAL'
  | 'RAG_RETRIEVAL'
  | 'LLM_CALL'
  | 'TOOL_CALL'
  | 'APPROVAL'
  | 'FINAL_RESPONSE'
  | 'ERROR'

export interface AgentTraceSummaryResponse {
  id: string
  agentId: string
  conversationId: string | null
  channel: TraceChannel
  executionType: TraceExecutionType
  status: TraceStatus
  startedAt: string
  completedAt: string | null
  durationMs: number | null
  totalTokens: number | null
  estimatedCostUsd: string | null
  costEstimated: boolean
  errorCode: string | null
}

export interface AgentTraceStepResponse {
  id: string
  stepType: TraceStepType
  name: string | null
  success: boolean
  startedAt: string | null
  durationMs: number | null
  inputSummary: string | null
  outputSummary: string | null
  inputTokens: number | null
  outputTokens: number | null
  model: string | null
  provider: string | null
  errorMessage: string | null
  sequenceNumber: number
  modelTier: string | null
  routeReason: string | null
}

export interface AgentTraceDetailResponse extends AgentTraceSummaryResponse {
  requestId: string | null
  totalInputTokens: number | null
  totalOutputTokens: number | null
  errorMessageSafe: string | null
  steps: AgentTraceStepResponse[]
}

export interface TraceReplayResponse {
  newTraceId: string
}
