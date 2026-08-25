/** Mirrors com.aiagent.platform.voice.dto.* / voice enums exactly. Never carries a telephony credential or raw transcript/audio content. */

export type VoiceConnectionStatus = 'NOT_CONNECTED' | 'CONNECTED' | 'ERROR' | 'DISCONNECTED'

export type AfterHoursBehavior = 'VOICEMAIL_MESSAGE' | 'TRANSFER' | 'END_CALL'

export type CallDirection = 'INBOUND' | 'OUTBOUND'

export type VoiceSessionStatus =
  | 'RINGING'
  | 'CONNECTED'
  | 'IN_PROGRESS'
  | 'WAITING'
  | 'COMPLETED'
  | 'FAILED'
  | 'TRANSFERRED'
  | 'NO_ANSWER'
  | 'BUSY'
  | 'CANCELED'

export type OutboundCallPurpose =
  | 'MANUAL'
  | 'LEAD_QUALIFICATION'
  | 'FOLLOW_UP'
  | 'REMINDER'
  | 'APPOINTMENT_REMINDER'
  | 'FEEDBACK'
  | 'RE_ENGAGEMENT'

export type OutboundCallScheduleStatus = 'SCHEDULED' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'CANCELED' | 'NO_ANSWER' | 'RETRY_PENDING'

export interface VoiceConnectionResponse {
  status: VoiceConnectionStatus
  provider: string | null
  phoneNumber: string | null
  defaultAgentId: string | null
  transferPhoneNumber: string | null
  /** Real-Time Voice V2 -- platform-wide (not per-organization): whether calls will use the streaming architecture or fall back to standard Gather/Say. */
  realtimeVoiceAvailable: boolean
  /** Real-Time Voice V3 -- platform-wide: whether LLM generation itself streams on top of realtime audio (requires realtimeVoiceAvailable). */
  llmStreamingAvailable: boolean
}

export interface ConnectVoiceRequest {
  phoneNumber: string
}

export interface SetVoiceDefaultAgentRequest {
  agentId: string
}

export interface SetVoiceTransferNumberRequest {
  transferPhoneNumber: string | null
}

export interface AgentVoiceConfigResponse {
  voiceEnabled: boolean
  voiceProvider: string
  voiceId: string | null
  language: string
  speakingRate: number
  greeting: string | null
  interruptionEnabled: boolean
  maxCallDurationSeconds: number
  fallbackMessage: string | null
  businessHoursStart: string | null
  businessHoursEnd: string | null
  businessHoursTimezone: string
  afterHoursBehavior: AfterHoursBehavior
  transcriptStorageEnabled: boolean
}

export type UpdateAgentVoiceConfigRequest = Omit<AgentVoiceConfigResponse, 'voiceProvider'>

export interface VoiceSessionResponse {
  id: string
  agentId: string
  direction: CallDirection
  phoneNumber: string
  status: VoiceSessionStatus
  startedAt: string | null
  endedAt: string | null
  durationSeconds: number | null
  outcome: string | null
  conversationId: string | null
  transcriptAvailable: boolean
  summary: string | null
  /** Real-Time Voice V2 -- whether this specific call used the streaming architecture (vs. standard Gather/Say). */
  usedRealtimeVoice: boolean
}

export interface ScheduleOutboundCallRequest {
  agentId: string
  phoneNumber: string
  customerIdentity: string | null
  purpose: OutboundCallPurpose
  scheduledAt: string
  timezone: string | null
  relatedLeadId: string | null
  relatedAppointmentId: string | null
}

export interface CallNowRequest {
  agentId: string
  phoneNumber: string
  customerIdentity: string | null
  purpose: OutboundCallPurpose
}

export interface OutboundCallScheduleResponse {
  id: string
  agentId: string
  phoneNumber: string
  purpose: OutboundCallPurpose
  scheduledAt: string
  timezone: string
  status: OutboundCallScheduleStatus
  attempts: number
  voiceSessionId: string | null
}
