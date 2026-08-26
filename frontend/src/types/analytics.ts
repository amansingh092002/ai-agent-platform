/** Mirrors com.aiagent.platform.analytics.dto.* exactly. */

export interface OutcomeSummaryResponse {
  rangeFrom: string
  rangeTo: string
  totalConversations: number
  uniqueCustomers: number
  leadsCreated: number
  qualifiedLeads: number
  appointmentsBooked: number
  appointmentsCompleted: number
  appointmentsCanceled: number
  humanHandoffs: number
  callsCompleted: number
  emailsSent: number
  crmSynced: number
  leadConversionRate: number | null
  appointmentConversionRate: number | null
  aiHandledPercentage: number | null
  averageResponseLatencyMs: number | null
  aiCostUsd: string | null
  costEstimated: boolean
  costPerQualifiedLead: string | null
  costPerAppointment: string | null
  estimatedBusinessValue: string | null
  estimatedBusinessValueLabel: string | null
  currency: string
}

export interface FunnelResponse {
  conversations: number
  leadsCreated: number
  qualifiedLeads: number
  appointmentsBooked: number
  appointmentsCompleted: number
}

export interface ChannelBreakdownResponse {
  channel: string
  conversations: number
  leadsCreated: number
  qualifiedLeads: number
  appointmentsBooked: number
  humanHandoffs: number
  callsCompleted: number
}

export interface AgentBreakdownResponse {
  agentId: string
  conversations: number
  leadsCreated: number
  qualifiedLeads: number
  appointmentsBooked: number
  humanHandoffs: number
  aiHandledPercentage: number | null
  aiCostUsd: string | null
  costEstimated: boolean
}

export interface CostAnalyticsResponse {
  aiCostUsd: string | null
  costEstimated: boolean
  qualifiedLeads: number
  appointmentsBooked: number
  costPerQualifiedLead: string | null
  costPerAppointment: string | null
}

export interface PolicyInteractionResponse {
  approvalsPending: number
  approvalsApproved: number
  approvalsRejected: number
  approvalsExpired: number
  approvalsExecuted: number
  approvalsFailed: number
  guardrailInteractionsBlocked: number
  guardrailInteractionsAllowed: number
  topGuardrailReasons: { reason: string; count: number }[]
}

export interface OutcomeEventResponse {
  id: string
  agentId: string
  conversationId: string | null
  channel: string | null
  outcomeType: string
  outcomeStatus: string
  sourceType: string
  sourceId: string
  occurredAt: string
  traceId: string | null
}

export interface OutcomeValueConfigResponse {
  currency: string
  estimatedValuePerLead: string | null
  estimatedValuePerAppointment: string | null
  estimatedValuePerConversion: string | null
}

export interface UpdateOutcomeValueConfigRequest {
  currency: string
  estimatedValuePerLead: number | null
  estimatedValuePerAppointment: number | null
  estimatedValuePerConversion: number | null
}

export interface AnalyticsRangeFilters {
  agentId?: string
  channel?: string
  from?: string
  to?: string
}
