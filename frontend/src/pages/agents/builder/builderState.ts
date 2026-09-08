import type { ComponentType, SVGProps } from 'react'
import type { AgentResponse } from '../../../types/agent'
import type { AgentTemplate, AgentTemplateKey } from '../../../types/agentTemplate'
import {
  AgentIcon,
  AnalyticsIcon,
  CalendarIcon,
  ConversationIcon,
  CustomerIcon,
  JourneyIcon,
  PhoneIcon,
} from '../../../components/ui/icons'

export type BuilderStepKey =
  | 'template'
  | 'identity'
  | 'responsibilities'
  | 'knowledge'
  | 'tools'
  | 'channels'
  | 'rules'
  | 'test'
  | 'review'
  | 'deploy'

export const BUILDER_STEPS: { key: BuilderStepKey; label: string }[] = [
  { key: 'template', label: 'Choose' },
  { key: 'identity', label: 'Identity & Goal' },
  { key: 'responsibilities', label: 'Responsibilities' },
  { key: 'knowledge', label: 'Knowledge' },
  { key: 'tools', label: 'Tools' },
  { key: 'channels', label: 'Channels' },
  { key: 'rules', label: 'Working Rules' },
  { key: 'test', label: 'Test' },
  { key: 'review', label: 'Review' },
  { key: 'deploy', label: 'Deploy' },
]

/** Purely decorative -- which existing icon represents each template in the "Choose" step's cards. */
export const TEMPLATE_ICONS: Record<AgentTemplateKey, ComponentType<SVGProps<SVGSVGElement>>> = {
  GENERIC: AgentIcon,
  HEALTHCARE_RECEPTIONIST: PhoneIcon,
  REAL_ESTATE_SALES: CustomerIcon,
  SALES: AnalyticsIcon,
  CUSTOMER_SUPPORT: ConversationIcon,
  LEAD_QUALIFICATION: CustomerIcon,
  APPOINTMENT_SETTER: CalendarIcon,
  FOLLOW_UP: JourneyIcon,
}

export type ChannelKey = 'WHATSAPP' | 'INSTAGRAM' | 'VOICE'

export interface BuilderState {
  templateKey: AgentTemplateKey | 'SCRATCH' | null
  template: AgentTemplate | null
  name: string
  role: string
  goal: string
  businessDescription: string
  tone: string
  responsibilities: string[]
  /** Set once the agent is actually created (end of the Identity step) -- every step from
   * Knowledge onward operates on this real, persisted agent via existing APIs. There is no
   * separate draft entity: the agent record itself, freshly created, IS the draft. */
  agent: AgentResponse | null
  /** Channels the user wants this employee on, picked in the Channels step -- the actual
   * `setDefaultAgent` calls are deliberately deferred to the Deploy step (see Step6Channels). */
  selectedChannels: ChannelKey[]
}

export const INITIAL_BUILDER_STATE: BuilderState = {
  templateKey: null,
  template: null,
  name: '',
  role: '',
  goal: '',
  businessDescription: '',
  tone: '',
  responsibilities: [],
  agent: null,
  selectedChannels: [],
}

const DEFAULT_SAFETY_LINE =
  "Never make up information you don't have -- if you're unsure, say so honestly and offer to connect the person with a human instead of guessing."

/**
 * Composes the actual `Agent.systemPrompt` from the wizard's business-friendly answers -- this is
 * the ONLY place "role/goal/responsibilities/tone" become real data, since the Agent entity has
 * no dedicated fields for them (see the backend's own Agent model). When a template was chosen,
 * its own carefully-written `suggestedSystemPrompt` (with its safety guidance already baked in)
 * is used as the foundation and the user's own answers are layered on top, rather than replacing
 * it -- so picking "Healthcare Receptionist" and then adding your own goal doesn't lose its
 * "never diagnose" guidance.
 */
export function composeSystemPrompt(state: BuilderState): string {
  const sections: string[] = []

  sections.push(
    state.template?.suggestedSystemPrompt ??
      `You are ${state.role.trim() || 'a helpful, professional AI employee'} for this business.`,
  )

  const details: string[] = []
  if (state.role.trim() && state.template) {
    details.push(`Role: ${state.role.trim()}`)
  }
  if (state.businessDescription.trim()) {
    details.push(`About this business: ${state.businessDescription.trim()}`)
  }
  if (state.goal.trim()) {
    details.push(`Your main goal: ${state.goal.trim()}`)
  }
  if (state.tone.trim()) {
    details.push(`Tone: ${state.tone.trim()}`)
  }
  if (state.responsibilities.length > 0) {
    details.push(`Your responsibilities:\n${state.responsibilities.map((item) => `- ${item}`).join('\n')}`)
  }
  if (details.length > 0) {
    sections.push(details.join('\n\n'))
  }

  sections.push(DEFAULT_SAFETY_LINE)

  return sections.join('\n\n')
}

/** Business-friendly default responsibilities suggested once a template is picked -- pre-filled,
 * never forced; the user can remove or add to them freely in the Responsibilities step. Derived
 * from the template's own `defaultWorkflowHints` (already written as action-oriented sentences)
 * rather than a second, separately-maintained list. */
export function suggestedResponsibilities(template: AgentTemplate | null): string[] {
  return template?.defaultWorkflowHints ?? []
}
