/** Mirrors com.aiagent.platform.tool.dto.* / ToolCategory / ToolRiskLevel / ToolExecutionPolicy exactly. */

export type ToolCategory = 'KNOWLEDGE' | 'COMMUNICATION' | 'CRM' | 'CALENDAR' | 'LEAD_MANAGEMENT' | 'UTILITY' | 'MEMORY'

export type ToolRiskLevel = 'READ_ONLY' | 'LOW_RISK' | 'HIGH_RISK'

export type ToolExecutionPolicy = 'AUTO_EXECUTE' | 'REQUIRE_APPROVAL' | 'DENY'

export interface AvailableToolResponse {
  toolName: string
  displayName: string
  description: string
  category: ToolCategory
  riskLevel: ToolRiskLevel
  requiresConfiguration: boolean
  configurationSchema: Record<string, unknown> | null
  enabled: boolean
  configurationJson: string | null
  /** Explicit per-agent override, or null if this agent uses the risk-based default. */
  policy: ToolExecutionPolicy | null
  /** What ToolPolicyEngine would actually decide right now -- always set; use this to display "current policy." */
  effectivePolicy: ToolExecutionPolicy
}

export interface AgentToolResponse {
  id: string
  agentId: string
  toolName: string
  enabled: boolean
  configurationJson: string | null
  policy: ToolExecutionPolicy | null
  createdAt: string
  updatedAt: string
}

export interface AgentToolRequest {
  toolName: string
  enabled: boolean
  configurationJson: string | null
  policy: ToolExecutionPolicy | null
}

export interface UpdateAgentToolsRequest {
  tools: AgentToolRequest[]
}

export interface PatchAgentToolRequest {
  enabled?: boolean
  configurationJson?: string | null
  policy?: ToolExecutionPolicy
}
