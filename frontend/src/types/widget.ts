/** Mirrors com.aiagent.platform.widget.dto.* exactly. */

export type WidgetLauncherPosition = 'BOTTOM_RIGHT' | 'BOTTOM_LEFT'

export interface WidgetConfigResponse {
  agentId: string
  configured: boolean
  publicId: string | null
  enabled: boolean
  title: string
  welcomeMessage: string | null
  launcherPosition: WidgetLauncherPosition
  themeColor: string
  placeholderText: string
  avatarUrl: string | null
  allowedOrigins: string | null
  embedSnippet: string | null
  createdAt: string | null
  updatedAt: string | null
}

export interface UpdateWidgetConfigRequest {
  title: string
  welcomeMessage: string | null
  launcherPosition: WidgetLauncherPosition
  themeColor: string
  placeholderText: string
  avatarUrl: string | null
  allowedOrigins: string | null
}
