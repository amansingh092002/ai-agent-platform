/** Mirrors com.aiagent.platform.conversation.dto.ChatRequest / ChatResponse / ChatMessageResponse exactly. */

export type ChatState = 'COMPLETED' | 'APPROVAL_REQUIRED' | 'FAILED'

export interface ChatMessageResponse {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  createdAt: string
}

export interface ChatResponse {
  conversationId: string
  state: ChatState
  message: ChatMessageResponse | null
  approvalId: string | null
  safeMessage: string | null
}

export interface ChatRequest {
  conversationId: string | null
  message: string
}
