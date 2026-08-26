/** Mirrors com.aiagent.platform.journey.dto.* / the journey enums exactly. */

export type ConversationChannel = 'WEB' | 'WHATSAPP' | 'VOICE' | 'INSTAGRAM'

export type JourneyStepType = 'TRIGGER' | 'WAIT' | 'CONDITION' | 'SEND_MESSAGE' | 'MAKE_CALL' | 'UPDATE_STAGE' | 'HUMAN_HANDOFF' | 'END'

export type JourneyTriggerType = 'LEAD_CREATED' | 'LEAD_QUALIFIED' | 'APPOINTMENT_BOOKED' | 'APPOINTMENT_COMPLETED' | 'CONVERSATION_STARTED' | 'OUTCOME_EVENT'

export type CustomerJourneyStage =
  | 'NEW'
  | 'CONTACTED'
  | 'QUALIFYING'
  | 'INTERESTED'
  | 'FOLLOW_UP'
  | 'APPOINTMENT_PENDING'
  | 'APPOINTMENT_BOOKED'
  | 'APPOINTMENT_COMPLETED'
  | 'CONVERTED'
  | 'LOST'
  | 'OPTED_OUT'

export type JourneyExecutionStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'CANCELED' | 'EXPIRED' | 'FAILED'

export type ChannelAvailabilityAction =
  | 'AVAILABLE'
  | 'NOT_SUBSCRIBED'
  | 'NOT_CONNECTED'
  | 'NOT_REACHABLE'
  | 'OPTED_OUT'
  | 'POLICY_BLOCKED'
  | 'OUTSIDE_BUSINESS_HOURS'
  | 'RATE_LIMITED'
  | 'APPROVAL_REQUIRED'
  | 'ERROR'

export type JourneyActionOutcome = 'SUCCESS' | 'FAILED' | 'SKIPPED'

export interface JourneyStepInput {
  stepType: JourneyStepType
  preferredChannel: ConversationChannel | null
  fallbackChannels: ConversationChannel[] | null
  waitMinutes: number | null
  purpose: string | null
  targetStage: CustomerJourneyStage | null
}

export interface JourneyStepResponse extends JourneyStepInput {
  id: string
  stepOrder: number
}

export interface JourneyResponse {
  id: string
  name: string
  description: string | null
  triggerType: JourneyTriggerType
  defaultAgentId: string
  enabled: boolean
  maxDurationMinutes: number
  version: number
  steps: JourneyStepResponse[]
  createdAt: string
  updatedAt: string
}

export interface CreateJourneyRequest {
  name: string
  description: string | null
  triggerType: JourneyTriggerType
  defaultAgentId: string
  maxDurationMinutes: number | null
  steps: JourneyStepInput[]
}

export interface UpdateJourneyRequest {
  name: string
  description: string | null
  maxDurationMinutes: number | null
  enabled: boolean
  steps: JourneyStepInput[]
}

export interface JourneyExecutionResponse {
  id: string
  journeyId: string
  customerId: string | null
  leadId: string | null
  agentId: string
  sourceChannel: ConversationChannel
  primaryChannel: ConversationChannel
  stage: CustomerJourneyStage
  currentStepOrder: number
  status: JourneyExecutionStatus
  nextRunAt: string | null
  attemptCount: number
  transitionCount: number
  startedAt: string
  expiresAt: string
  endedReason: string | null
}

export interface JourneyActionAttemptResponse {
  id: string
  stepId: string
  attemptNumber: number
  requestedChannel: ConversationChannel
  selectedChannel: ConversationChannel | null
  decision: ChannelAvailabilityAction
  reasonCode: string | null
  fallbackAttempted: boolean
  outcome: JourneyActionOutcome
  createdAt: string
}
