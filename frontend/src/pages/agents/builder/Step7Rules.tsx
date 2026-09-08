import { Link } from 'react-router-dom'
import { SectionHeader } from '../../../components/ui/SectionHeader'
import { Card } from '../../../components/ui/Card'
import { Button } from '../../../components/ui/Button'
import { AgentGuardrailsTab } from '../AgentGuardrailsTab'
import type { BuilderState } from './builderState'
import styles from './EmbeddedStep.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  onNext: () => void
  onBack: () => void
}

/**
 * Reuses the exact same `AgentGuardrailsTab` (agent-level overrides: human hand-off, approval
 * requirements, response length, blocked/escalation topics) rather than a parallel rule system.
 * Working hours are an ORGANIZATION-wide setting (they'd affect every agent, not just this one),
 * so this step links to it instead of duplicating it; multi-step follow-up behavior belongs to
 * the existing Journey engine, not this builder (see the phase's own "configure the employee,
 * don't replace Journey functionality" requirement).
 */
export function Step7Rules({ organizationId, state, onNext, onBack }: Props) {
  return (
    <div className={styles.stack}>
      <SectionHeader
        title="Working Rules"
        description="Set boundaries for how this AI Employee behaves -- when it should hand off to a human, and what it should never do."
      />
      <AgentGuardrailsTab organizationId={organizationId} agentId={state.agent!.id} />

      <Card title="Also worth knowing">
        <ul className={styles.notesList}>
          <li>
            Business hours apply to every AI Employee in your organization -- manage them from{' '}
            <Link to={`/organizations/${organizationId}/settings`}>Settings → Guardrails</Link>.
          </li>
          <li>
            Multi-step follow-ups (e.g. "try again in 2 days, then hand off") are configured separately in{' '}
            <Link to={`/organizations/${organizationId}/journeys`}>Follow-ups &amp; Automations</Link> once this employee is deployed.
          </li>
        </ul>
      </Card>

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
