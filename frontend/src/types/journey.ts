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

/** Phase Q1's closed condition-field whitelist -- see backend ConditionField's Javadoc. Never a raw JSON/property-path -- the UI must only ever offer these as a dropdown. */
export type ConditionField =
  | 'CUSTOMER_CHANNEL'
  | 'CUSTOMER_OPTED_OUT'
  | 'CUSTOMER_HAS_WHATSAPP'
  | 'CUSTOMER_HAS_PHONE'
  | 'CUSTOMER_HAS_INSTAGRAM'
  | 'LEAD_STATUS'
  | 'LEAD_SOURCE_CHANNEL'
  | 'JOURNEY_STAGE'
  | 'JOURNEY_ATTEMPT_COUNT'
  | 'APPOINTMENT_STATUS'
  | 'APPOINTMENT_SCHEDULED_AT'
  | 'LAST_INTERACTION_CHANNEL'
  | 'LAST_INTERACTION_DIRECTION'
  | 'LAST_INTERACTION_AT'
  | 'CUSTOMER_LAST_RESPONSE_AT'
  | 'CURRENT_TIME_BUSINESS_HOURS'
  | 'CHANNEL_AVAILABLE'
  | 'CUSTOMER_REPLIED'

export type ConditionOperator =
  | 'EQUALS'
  | 'NOT_EQUALS'
  | 'GREATER_THAN'
  | 'LESS_THAN'
  | 'GREATER_THAN_OR_EQUAL'
  | 'LESS_THAN_OR_EQUAL'
  | 'IS_TRUE'
  | 'IS_FALSE'
  | 'IS_PRESENT'
  | 'IS_NOT_PRESENT'
  | 'IN'
  | 'NOT_IN'

/** Operators that never read a condition value -- the UI must hide the value input for these. */
export const CONDITION_OPERATORS_WITHOUT_VALUE: ConditionOperator[] = ['IS_TRUE', 'IS_FALSE', 'IS_PRESENT', 'IS_NOT_PRESENT']

export type ChannelSelectionMode = 'FIXED' | 'SMART'

export type ActionHint = 'GENERIC' | 'URGENT' | 'VISUAL' | 'REMINDER'

export interface JourneyStepInput {
  stepType: JourneyStepType
  preferredChannel: ConversationChannel | null
  fallbackChannels: ConversationChannel[] | null
  waitMinutes: number | null
  purpose: string | null
  targetStage: CustomerJourneyStage | null
  conditionField: ConditionField | null
  conditionOperator: ConditionOperator | null
  conditionValue: string | null
  /** 0-based index into this SAME request's `steps` array -- never a step id, see the backend DTO's Javadoc. */
  onTrueStepIndex: number | null
  onFalseStepIndex: number | null
  channelSelectionMode: ChannelSelectionMode | null
  actionHint: ActionHint | null
}

export interface JourneyStepResponse extends JourneyStepInput {
  id: string
  stepOrder: number
  onTrueStepId: string | null
  onFalseStepId: string | null
}

export function emptyStepInput(stepType: JourneyStepType): JourneyStepInput {
  return {
    stepType,
    preferredChannel: null,
    fallbackChannels: null,
    waitMinutes: null,
    purpose: null,
    targetStage: null,
    conditionField: null,
    conditionOperator: null,
    conditionValue: null,
    onTrueStepIndex: null,
    onFalseStepIndex: null,
    channelSelectionMode: null,
    actionHint: null,
  }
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
  /** Phase Q1: SmartChannelSelector's human-readable "why this channel won" explanation -- null for a FIXED-mode step. */
  selectionReason: string | null
  createdAt: string
}

/** Phase Q1: one CONDITION step's evaluation trace -- see backend JourneyConditionEvaluation. */
export interface JourneyConditionEvaluationResponse {
  id: string
  stepId: string
  conditionField: ConditionField
  conditionOperator: ConditionOperator
  conditionValue: string | null
  result: boolean
  nextStepId: string | null
  createdAt: string
}
