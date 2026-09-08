import type { ConversationChannel, JourneyExecutionResponse } from './journey'

export interface CustomerSummary {
  id: string
  organizationId: string
  displayName: string | null
  primaryLeadId: string | null
  createdAt: string
  updatedAt: string
}

export interface CustomerChannelIdentityResponse {
  channel: ConversationChannel
  externalIdentity: string
  verified: boolean
  reachable: boolean
  optedOut: boolean
}

export interface LeadSummaryResponse {
  id: string
  name: string
  status: string
  source: string | null
  createdAt: string
}

export interface CustomerProfileResponse {
  id: string
  displayName: string | null
  channels: CustomerChannelIdentityResponse[]
  leads: LeadSummaryResponse[]
  journeyExecutions: JourneyExecutionResponse[]
  createdAt: string
}

export type CustomerActivityType = 'CONVERSATION' | 'LEAD' | 'APPOINTMENT' | 'JOURNEY_EXECUTION'

/** Phase Q1's unified Customer 360 timeline entry (section 15). */
export interface CustomerTimelineEntry {
  type: CustomerActivityType
  id: string
  occurredAt: string
  summary: string
}

export interface CustomerTimelineResponse {
  entries: CustomerTimelineEntry[]
  page: number
  size: number
  totalElements: number
  hasMore: boolean
}
