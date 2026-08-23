import type { OrganizationResponse } from './organization'

/** Mirrors com.aiagent.platform.dashboard.dto.DashboardOverviewResponse exactly. */
export interface DashboardOverviewResponse {
  organization: OrganizationResponse
  currentUserRole: string
  totalAgents: number
  activeAgents: number
  totalConversations: number
  currentMonthTokenUsage: number
  currentMonthRequestUsage: number
  monthlyTokenLimit: number | null
  monthlyRequestLimit: number | null
}
