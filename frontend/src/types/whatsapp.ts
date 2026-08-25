/** Mirrors com.aiagent.platform.whatsapp.dto.* / WhatsAppConnectionStatus exactly. Never carries an access token. */

export type WhatsAppConnectionStatus = 'NOT_CONNECTED' | 'CONNECTED' | 'ERROR' | 'DISCONNECTED'

export interface WhatsAppConnectionResponse {
  status: WhatsAppConnectionStatus
  provider: string | null
  displayPhoneNumber: string | null
  externalBusinessName: string | null
  defaultAgentId: string | null
}

export interface ConnectWhatsAppRequest {
  code: string
  phoneNumberId: string
  businessAccountId: string | null
}

export interface SetWhatsAppDefaultAgentRequest {
  agentId: string
}
