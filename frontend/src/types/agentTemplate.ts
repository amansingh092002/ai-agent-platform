/** Mirrors com.aiagent.platform.agent.template.AgentTemplate / AgentTemplateKey exactly. */

export type AgentTemplateKey =
  | 'GENERIC'
  | 'HEALTHCARE_RECEPTIONIST'
  | 'REAL_ESTATE_SALES'
  | 'SALES'
  | 'CUSTOMER_SUPPORT'
  | 'LEAD_QUALIFICATION'
  | 'APPOINTMENT_SETTER'
  | 'FOLLOW_UP'

export interface AgentTemplateVoiceDefaults {
  greeting: string
  language: string
  fallbackMessage: string
  businessHoursStart: string | null
  businessHoursEnd: string | null
  businessHoursTimezone: string
  afterHoursBehavior: string
  maxCallDurationSeconds: number
}

export interface AgentTemplate {
  key: AgentTemplateKey
  displayName: string
  description: string
  suggestedAgentName: string
  suggestedSystemPrompt: string
  defaultToolNames: string[]
  defaultPolicies: string[]
  defaultWorkflowHints: string[]
  voiceDefaults: AgentTemplateVoiceDefaults
}
