import type { PageResponse } from './common'

/** Mirrors com.aiagent.platform.llm.dto.* exactly. */

export interface UsageRecordResponse {
  id: string
  agentId: string
  provider: string
  model: string
  inputTokens: number
  outputTokens: number
  totalTokens: number
  status: 'SUCCESS' | 'FAILURE'
  createdAt: string
}

export interface UsageByAgentResponse {
  agentId: string
  totalRequests: number
  totalTokens: number
}

export interface UsageByProviderModelResponse {
  provider: string
  model: string
  totalRequests: number
  totalTokens: number
}

export interface UsageSummaryResponse {
  totalRequests: number
  successfulRequests: number
  failedRequests: number
  totalInputTokens: number
  totalOutputTokens: number
  totalTokens: number
  byAgent: UsageByAgentResponse[]
  byProviderModel: UsageByProviderModelResponse[]
  records: PageResponse<UsageRecordResponse>
}

export interface UsageFilters {
  from?: string
  to?: string
  agentId?: string
  provider?: string
  model?: string
  page?: number
  size?: number
}
