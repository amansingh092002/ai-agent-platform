/** Mirrors com.aiagent.platform.crm.dto.* / CrmConnectionStatus exactly. Never carries a token. */

export type CrmConnectionStatus = 'NOT_CONNECTED' | 'CONNECTED' | 'ERROR' | 'DISCONNECTED'

export interface CrmConnectionResponse {
  status: CrmConnectionStatus
  provider: string | null
  externalAccountId: string | null
}

export interface ConnectHubSpotResponse {
  authorizationUrl: string
}
