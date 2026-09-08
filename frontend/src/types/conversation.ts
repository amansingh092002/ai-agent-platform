import type { PageResponse } from './common'

/** Mirrors com.aiagent.platform.conversation.dto.* exactly. */

export type ConversationStatus = 'ACTIVE' | 'CLOSED'

export interface ConversationSummaryResponse {
  id: string
  organizationId: string
  agentId: string
  visitorId: string
  status: ConversationStatus
  createdAt: string
  updatedAt: string
  channel: string
  customerId: string | null
}

export interface ChatMessageResponse {
  id: string
  role: 'SYSTEM' | 'USER' | 'ASSISTANT'
  content: string
  createdAt: string
}

export interface ConversationDetailResponse {
  id: string
  organizationId: string
  agentId: string
  visitorId: string
  status: ConversationStatus
  createdAt: string
  updatedAt: string
  messages: ChatMessageResponse[]
  channel: string
  customerId: string | null
}

export interface ConversationFilters {
  agentId?: string
  status?: ConversationStatus
  from?: string
  to?: string
  page?: number
  size?: number
}

export type PagedConversations = PageResponse<ConversationSummaryResponse>
