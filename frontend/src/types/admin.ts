/** Mirrors com.aiagent.platform.admin.dto.* exactly. */

export interface CreateClientRequest {
  businessName: string
  email: string
}

/** Mirrors ClientOnboardingService's own invitationStatus() literals. */
export type ClientInvitationStatus = 'NONE' | 'PENDING' | 'ACCEPTED' | 'EXPIRED' | 'CANCELED'

export interface ClientSummaryResponse {
  organizationId: string
  businessName: string
  organizationStatus: string
  invitationEmail: string | null
  invitationStatus: ClientInvitationStatus
  plan: string
  agentCount: number
}

export interface ClientDetailResponse {
  organizationId: string
  businessName: string
  slug: string
  organizationStatus: string
  invitationEmail: string | null
  invitationStatus: ClientInvitationStatus
  invitedAt: string | null
  plan: string
  agentCount: number
  whatsappConnected: boolean
  instagramConnected: boolean
  voiceConnected: boolean
}
