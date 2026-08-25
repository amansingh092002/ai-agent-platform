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

/** {@code state} tells us which of the three shapes this actually is -- {@code message} is only ever set for COMPLETED (see ChatResponse's own Javadoc on the backend). The widget never receives the tool name/arguments for APPROVAL_REQUIRED/FAILED, only {@code safeMessage}. */
export type ChatState = 'COMPLETED' | 'APPROVAL_REQUIRED' | 'FAILED'

export interface ChatResponse {
  conversationId: string
  state: ChatState
  message: ChatMessageResponse | null
  approvalId: string | null
  safeMessage: string | null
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
