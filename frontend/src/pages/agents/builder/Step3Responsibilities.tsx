import { useState } from 'react'
import { agentsApi } from '../../../api/agents'
import { Button } from '../../../components/ui/Button'
import { Input } from '../../../components/ui/Input'
import { CloseIcon, PlusIcon } from '../../../components/ui/icons'
import { toFriendlyError } from '../../../utils/errors'
import { StepShell } from './StepShell'
import { composeSystemPrompt, type BuilderState } from './builderState'
import styles from './Step3Responsibilities.module.css'

const SUGGESTIONS = [
  'Answer customer questions',
  'Qualify leads',
  'Collect contact information',
  'Recommend products',
  'Schedule appointments',
  'Follow up with interested leads',
]

interface Props {
  organizationId: string
  state: BuilderState
  update: (patch: Partial<BuilderState>) => void
  onNext: () => void
  onBack: () => void
}

export function Step3Responsibilities({ organizationId, state, update, onNext, onBack }: Props) {
  const [draft, setDraft] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const availableSuggestions = [...new Set([...SUGGESTIONS, ...(state.template?.defaultWorkflowHints ?? [])])].filter(
    (item) => !state.responsibilities.includes(item),
  )

  function addResponsibility(text: string) {
    const trimmed = text.trim()
    if (!trimmed || state.responsibilities.includes(trimmed)) {
      return
    }
    update({ responsibilities: [...state.responsibilities, trimmed] })
    setDraft('')
  }

  function removeResponsibility(text: string) {
    update({ responsibilities: state.responsibilities.filter((item) => item !== text) })
  }

  async function handleNext() {
    if (!state.agent) {
      setError('Something went wrong -- please go back and complete Identity & Goal first.')
      return
    }
    setError(null)
    setIsSaving(true)
    try {
      const updated = await agentsApi.update(organizationId, state.agent.id, {
        name: state.agent.name,
        description: state.agent.description,
        systemPrompt: composeSystemPrompt(state),
        provider: state.agent.provider as 'ANTHROPIC' | 'OPENAI',
        model: state.agent.model,
        temperature: state.agent.temperature,
        maxTokens: state.agent.maxTokens,
      })
      update({ agent: updated })
      onNext()
    } catch (err) {
      setError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <StepShell
      title="Responsibilities"
      description="What should this AI Employee actually do? Add as many as apply."
      error={error}
      onBack={onBack}
      onNext={handleNext}
      isNextLoading={isSaving}
    >
      {state.responsibilities.length > 0 && (
        <ul className={styles.list}>
          {state.responsibilities.map((item) => (
            <li key={item} className={styles.item}>
              <span>{item}</span>
              <button type="button" className={styles.remove} onClick={() => removeResponsibility(item)} aria-label={`Remove "${item}"`}>
                <CloseIcon width={14} height={14} />
              </button>
            </li>
          ))}
        </ul>
      )}

      <div className={styles.addRow}>
        <Input
          value={draft}
          placeholder="Add a responsibility..."
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault()
              addResponsibility(draft)
            }
          }}
        />
        <Button type="button" variant="secondary" onClick={() => addResponsibility(draft)}>
          <PlusIcon width={16} height={16} /> Add
        </Button>
      </div>

      {availableSuggestions.length > 0 && (
        <div>
          <p className={styles.suggestionsLabel}>Suggestions</p>
          <div className={styles.suggestions}>
            {availableSuggestions.map((suggestion) => (
              <button key={suggestion} type="button" className={styles.suggestion} onClick={() => addResponsibility(suggestion)}>
                <PlusIcon width={13} height={13} /> {suggestion}
              </button>
            ))}
          </div>
        </div>
      )}
    </StepShell>
  )
}
