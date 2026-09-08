import { SectionHeader } from '../../../components/ui/SectionHeader'
import { Button } from '../../../components/ui/Button'
import { AgentKnowledgeBasesTab } from '../AgentKnowledgeBasesTab'
import type { BuilderState } from './builderState'
import styles from './EmbeddedStep.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  onNext: () => void
  onBack: () => void
}

/**
 * Reuses the exact same `AgentKnowledgeBasesTab` the Admin agent detail page uses -- same
 * component, same API calls, same "select existing knowledge bases" behavior -- never a second
 * knowledge/RAG system. This step exists only to give it wizard chrome (a description of *why*
 * knowledge matters here, and Back/Continue navigation).
 */
export function Step4Knowledge({ organizationId, state, onNext, onBack }: Props) {
  return (
    <div className={styles.stack}>
      <SectionHeader
        title="Knowledge"
        description="Give your AI Employee grounded knowledge so it can answer questions accurately instead of guessing."
      />
      <AgentKnowledgeBasesTab organizationId={organizationId} agentId={state.agent!.id} />
      <div className={styles.actions}>
        <Button type="button" variant="secondary" onClick={onBack}>
          Back
        </Button>
        <Button type="button" onClick={onNext}>
          Continue
        </Button>
      </div>
    </div>
  )
}
