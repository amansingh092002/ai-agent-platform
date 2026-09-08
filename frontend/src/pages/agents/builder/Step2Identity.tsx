import { useState } from 'react'
import { agentsApi } from '../../../api/agents'
import { FormField } from '../../../components/ui/FormField'
import { Input, Textarea } from '../../../components/ui/Input'
import { toFriendlyError } from '../../../utils/errors'
import { StepShell } from './StepShell'
import { composeSystemPrompt, type BuilderState } from './builderState'

const DEFAULT_PROVIDER = 'ANTHROPIC' as const
const DEFAULT_MODEL = 'claude-sonnet-5'
const DEFAULT_TEMPERATURE = 0.7
const DEFAULT_MAX_TOKENS = 1024

interface Props {
  organizationId: string
  state: BuilderState
  update: (patch: Partial<BuilderState>) => void
  onNext: () => void
  onBack: () => void
}

/**
 * Collects the business-friendly Identity & Goal answers, then either creates or (on a later
 * revisit) updates the real {@code Agent} -- see {@code builderState.composeSystemPrompt} for how
 * these answers become the actual {@code systemPrompt}. Provider/model/temperature/max-tokens are
 * never shown here: Client users get sensible platform defaults, exactly the same "advanced
 * configuration stays Admin-only" boundary {@code AgentDetailPage}'s tabs already draw.
 */
export function Step2Identity({ organizationId, state, update, onNext, onBack }: Props) {
  const [isSaving, setIsSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const canContinue = state.name.trim().length > 0 && state.goal.trim().length > 0

  async function handleNext() {
    if (!canContinue) {
      setError('Give your AI Employee a name and a main goal before continuing.')
      return
    }
    setError(null)
    setIsSaving(true)
    try {
      const systemPrompt = composeSystemPrompt(state)
      if (state.agent) {
        const updated = await agentsApi.update(organizationId, state.agent.id, {
          name: state.name.trim(),
          description: state.goal.trim() || null,
          systemPrompt,
          provider: state.agent.provider as 'ANTHROPIC' | 'OPENAI',
          model: state.agent.model,
          temperature: state.agent.temperature,
          maxTokens: state.agent.maxTokens,
        })
        update({ agent: updated })
      } else {
        const created = await agentsApi.create(organizationId, {
          name: state.name.trim(),
          description: state.goal.trim() || null,
          systemPrompt,
          provider: DEFAULT_PROVIDER,
          model: DEFAULT_MODEL,
          temperature: DEFAULT_TEMPERATURE,
          maxTokens: DEFAULT_MAX_TOKENS,
        })
        update({ agent: created })
      }
      onNext()
    } catch (err) {
      setError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <StepShell
      title="Identity & Goal"
      description="Tell us who this AI Employee is and what they're here to do."
      error={error}
      onBack={onBack}
      onNext={handleNext}
      isNextLoading={isSaving}
    >
      <FormField label="AI Employee name" htmlFor="employeeName" required hint='e.g. "Sales Assistant"'>
        <Input id="employeeName" maxLength={150} value={state.name} onChange={(e) => update({ name: e.target.value })} autoFocus />
      </FormField>

      <FormField label="Role" htmlFor="employeeRole" hint='e.g. "Sales assistant for our online store"'>
        <Input id="employeeRole" maxLength={200} value={state.role} onChange={(e) => update({ role: e.target.value })} />
      </FormField>

      <FormField label="Main goal" htmlFor="employeeGoal" required hint='e.g. "Qualify inbound leads and book demos"'>
        <Textarea id="employeeGoal" rows={2} maxLength={500} value={state.goal} onChange={(e) => update({ goal: e.target.value })} />
      </FormField>

      <FormField label="About your business" htmlFor="businessDescription" hint="A sentence or two of context this employee should know.">
        <Textarea
          id="businessDescription"
          rows={3}
          maxLength={1000}
          value={state.businessDescription}
          onChange={(e) => update({ businessDescription: e.target.value })}
        />
      </FormField>

      <FormField label="Communication tone" htmlFor="employeeTone" hint='e.g. "Warm and professional" or "Friendly and casual"'>
        <Input id="employeeTone" maxLength={200} value={state.tone} onChange={(e) => update({ tone: e.target.value })} />
      </FormField>
    </StepShell>
  )
}
