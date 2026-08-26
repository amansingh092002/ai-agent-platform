/** Mirrors com.aiagent.platform.instagram.dto.* / InstagramConnectionStatus exactly. Never carries an access token. */

export type InstagramConnectionStatus = 'NOT_CONNECTED' | 'CONNECTED' | 'ERROR' | 'DISCONNECTED'

export interface InstagramConnectionResponse {
  status: InstagramConnectionStatus
  username: string | null
  displayName: string | null
  defaultAgentId: string | null
}

export interface InitiateInstagramConnectionResponse {
  authorizationUrl: string
}

export interface SetInstagramDefaultAgentRequest {
  agentId: string
}
