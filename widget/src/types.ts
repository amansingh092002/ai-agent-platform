/** Mirrors com.aiagent.platform.widget.dto.PublicWidgetConfigResponse exactly. */
export interface PublicWidgetConfig {
  publicId: string
  title: string
  welcomeMessage: string | null
  launcherPosition: 'BOTTOM_RIGHT' | 'BOTTOM_LEFT'
  themeColor: string
  placeholderText: string
  avatarUrl: string | null
}

/** Mirrors com.aiagent.platform.conversation.dto.ChatMessageResponse/ChatResponse exactly. */
export interface ChatMessageResponse {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  createdAt: string
}

export interface ChatResponse {
  conversationId: string
  message: ChatMessageResponse
}

/** Mirrors com.aiagent.platform.common.web.ApiError -- every error response this widget can receive. */
export interface ApiError {
  status: number
  message: string
  errorCode: string | null
  timestamp: string
  requestId: string | null
}

export interface DisplayMessage {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
}
