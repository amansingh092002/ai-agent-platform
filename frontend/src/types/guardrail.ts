/** Mirrors com.aiagent.platform.guardrail.dto.* exactly. `null` fields mean "not configured -- platform default applies." */

export type PiiAction = 'ALLOW' | 'REDACT' | 'BLOCK_AND_RESPOND' | 'ESCALATE'
export type PromptInjectionAction = 'ALLOW' | 'ESCALATE' | 'BLOCK_AND_RESPOND'

export interface OrganizationGuardrailPolicyResponse {
  blockedTopics: string[]
  escalationTopics: string[]
  piiAction: PiiAction | null
  forbiddenOutputPhrases: string[]
  requiredDisclaimer: string | null
  maxResponseLength: number | null
  maxEmailRecipients: number | null
  blockedEmailDomains: string[]
  transferToHumanEnabled: boolean | null
  businessHoursEnabled: boolean | null
  businessHoursStart: string | null
  businessHoursEnd: string | null
  businessHoursTimezone: string | null
  requireApprovalForAllTools: boolean | null
  promptInjectionAction: PromptInjectionAction | null
}

export interface UpdateOrganizationGuardrailPolicyRequest {
  blockedTopics: string[] | null
  escalationTopics: string[] | null
  piiAction: PiiAction | null
  forbiddenOutputPhrases: string[] | null
  requiredDisclaimer: string | null
  maxResponseLength: number | null
  maxEmailRecipients: number | null
  blockedEmailDomains: string[] | null
  transferToHumanEnabled: boolean | null
  businessHoursEnabled: boolean | null
  businessHoursStart: string | null
  businessHoursEnd: string | null
  businessHoursTimezone: string | null
  requireApprovalForAllTools: boolean | null
  promptInjectionAction: PromptInjectionAction | null
}

export interface AgentGuardrailPolicyResponse {
  blockedTopics: string[]
  escalationTopics: string[]
  piiAction: PiiAction | null
  maxResponseLength: number | null
  requireApprovalForAllTools: boolean | null
  transferToHumanEnabled: boolean | null
}

export interface UpdateAgentGuardrailPolicyRequest {
  blockedTopics: string[] | null
  escalationTopics: string[] | null
  piiAction: PiiAction | null
  maxResponseLength: number | null
  requireApprovalForAllTools: boolean | null
  transferToHumanEnabled: boolean | null
}
