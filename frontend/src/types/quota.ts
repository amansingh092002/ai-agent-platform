/** Mirrors com.aiagent.platform.llm.dto.* exactly. */

export interface QuotaResponse {
  organizationId: string
  configured: boolean
  enabled: boolean
  monthlyTokenLimit: number | null
  monthlyRequestLimit: number | null
  dailyRequestLimit: number | null
}

export interface UpdateQuotaRequest {
  enabled: boolean
  monthlyTokenLimit: number
  monthlyRequestLimit: number
  dailyRequestLimit: number | null
}
