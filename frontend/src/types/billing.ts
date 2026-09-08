/** Mirrors com.aiagent.platform.billing.* / com.aiagent.platform.billing.dto.* exactly. Never carries a Stripe secret key, webhook secret, or raw customer/subscription id. */

export type BillingPlan = 'FREE' | 'STARTER' | 'PRO' | 'BUSINESS'

export type SubscriptionStatus = 'NONE' | 'TRIALING' | 'ACTIVE' | 'PAST_DUE' | 'CANCELED' | 'INCOMPLETE' | 'UNPAID'

export interface BillingResponse {
  plan: BillingPlan
  subscriptionStatus: SubscriptionStatus
  currentPeriodStart: string | null
  currentPeriodEnd: string | null
  cancelAtPeriodEnd: boolean
  trialEnd: string | null
  maxAgents: number
  maxKnowledgeBases: number
  maxDocuments: number
  maxTeamMembers: number
  calendarEnabled: boolean
  crmEnabled: boolean
  emailEnabled: boolean
  memoryEnabled: boolean
  widgetEnabled: boolean
  whatsappEnabled: boolean
  instagramEnabled: boolean
  voiceEnabled: boolean
  journeyAutomationEnabled: boolean
}

export interface BillingUsageResponse {
  periodStart: string
  includedRequestLimit: number
  usedRequests: number
  remainingRequests: number
  includedInputTokenLimit: number
  usedInputTokens: number
  remainingInputTokens: number
  includedOutputTokenLimit: number
  usedOutputTokens: number
  remainingOutputTokens: number
}

export interface PlanCatalogEntry {
  plan: BillingPlan
  monthlyRequestLimit: number
  monthlyInputTokenLimit: number
  monthlyOutputTokenLimit: number
  maxAgents: number
  maxKnowledgeBases: number
  maxDocuments: number
  maxTeamMembers: number
  calendarEnabled: boolean
  crmEnabled: boolean
  emailEnabled: boolean
  memoryEnabled: boolean
  widgetEnabled: boolean
}

export interface CheckoutRequest {
  plan: BillingPlan
}

export interface CheckoutResponse {
  checkoutUrl: string
}

export interface PortalResponse {
  portalUrl: string
}
