/** Mirrors com.aiagent.platform.agent.dto.* exactly. */

export type LlmProviderType = 'OPENAI' | 'ANTHROPIC'

export type AgentStatus = 'ACTIVE' | 'INACTIVE' | 'ARCHIVED'

export interface AgentResponse {
  id: string
  organizationId: string
  name: string
  description: string | null
  systemPrompt: string
  provider: string
  model: string
  temperature: number
  maxTokens: number
  status: AgentStatus
  createdAt: string
  updatedAt: string
  modelRoutingMode: string
  preferredModelTier: string | null
  maxModelTier: string | null
}

export interface CreateAgentRequest {
  name: string
  description: string | null
  systemPrompt: string
  provider: LlmProviderType
  model: string
  temperature: number
  maxTokens: number
}

/** Same shape as CreateAgentRequest -- full replacement, not a partial patch (status changes via its own endpoint). */
export type UpdateAgentRequest = CreateAgentRequest

export interface UpdateAgentStatusRequest {
  status: AgentStatus
}

export interface AgentStatsResponse {
  agentId: string
  totalConversations: number
  activeConversations: number
  totalMessages: number
  totalTokens: number
  successfulRequests: number
  failedRequests: number
}

export interface EmbedConfigResponse {
  agentId: string
  enabled: boolean
}
