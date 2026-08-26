/** Mirrors com.aiagent.platform.router.dto.* exactly. */

export type ModelRoutingMode = 'FIXED' | 'AUTO'

export type ModelTier = 'FAST' | 'BALANCED' | 'PREMIUM'

export interface ModelRoutingConfigResponse {
  modelRoutingMode: ModelRoutingMode
  preferredModelTier: ModelTier | null
  maxModelTier: ModelTier | null
}

export interface UpdateModelRoutingConfigRequest {
  modelRoutingMode: ModelRoutingMode
  preferredModelTier: ModelTier | null
  maxModelTier: ModelTier | null
}

export interface RouteExplanationRequest {
  input: string
  toolsOffered: boolean
  hasRagContext: boolean
  hasMemoryContext: boolean
}

export interface RouteExplanationResponse {
  provider: string
  model: string
  tier: string
  reasonCode: string
  estimatedCostUsd: string | null
  costEstimated: boolean
  fallbackCandidates: string[]
}
