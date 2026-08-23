import { apiClient } from './client'
import type { ConversationDetailResponse, ConversationFilters, PagedConversations } from '../types/conversation'

/** Mirrors ConversationAdminController exactly (/api/organizations/{organizationId}/conversations/**) -- read-only, never sends chat messages. */
export const conversationsApi = {
  list: (organizationId: string, filters: ConversationFilters) =>
    apiClient
      .get<PagedConversations>(`/api/organizations/${organizationId}/conversations`, { params: filters })
      .then((r) => r.data),

  get: (organizationId: string, conversationId: string) =>
    apiClient
      .get<ConversationDetailResponse>(`/api/organizations/${organizationId}/conversations/${conversationId}`)
      .then((r) => r.data),
}
