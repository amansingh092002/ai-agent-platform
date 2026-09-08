import { SectionHeader } from '../../../components/ui/SectionHeader'
import { Button } from '../../../components/ui/Button'
import { AgentToolsTab } from '../AgentToolsTab'
import type { BuilderState } from './builderState'
import styles from './EmbeddedStep.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  onNext: () => void
  onBack: () => void
}

/** Reuses the exact same `AgentToolsTab` the Admin agent detail page uses -- only tools already
 * available to this organization are ever shown, and enabling one goes through the existing,
 * unmodified tool-assignment endpoint (which itself re-checks plan entitlement server-side). */
export function Step5Tools({ organizationId, state, onNext, onBack }: Props) {
  return (
    <div className={styles.stack}>
      <SectionHeader
        title="Tools"
        description="Turn on the actions this AI Employee is allowed to take, like checking availability or booking an appointment."
      />
      <AgentToolsTab organizationId={organizationId} agentId={state.agent!.id} />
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
