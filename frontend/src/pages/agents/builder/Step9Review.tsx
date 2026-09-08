import { useAsync } from '../../../hooks/useAsync'
import { knowledgeApi } from '../../../api/knowledge'
import { toolsApi } from '../../../api/tools'
import { guardrailsApi } from '../../../api/guardrails'
import { Alert } from '../../../components/ui/Alert'
import { Badge } from '../../../components/ui/Badge'
import { StepShell } from './StepShell'
import type { BuilderState } from './builderState'
import styles from './Step9Review.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  onNext: () => void
  onBack: () => void
}

const APPOINTMENT_KEYWORDS = ['appointment', 'schedul', 'booking', 'book a']

export function Step9Review({ organizationId, state, onNext, onBack }: Props) {
  const agentId = state.agent!.id
  const { data: knowledgeBases } = useAsync(() => knowledgeApi.listAgentKnowledgeBases(organizationId, agentId), [organizationId, agentId])
  const { data: configuredTools } = useAsync(() => toolsApi.listConfigured(organizationId, agentId), [organizationId, agentId])
  const { data: guardrails } = useAsync(() => guardrailsApi.getAgentPolicy(organizationId, agentId), [organizationId, agentId])

  const enabledTools = (configuredTools ?? []).filter((tool) => tool.enabled)
  const mentionsAppointments =
    APPOINTMENT_KEYWORDS.some((keyword) => state.goal.toLowerCase().includes(keyword)) ||
    state.responsibilities.some((item) => APPOINTMENT_KEYWORDS.some((keyword) => item.toLowerCase().includes(keyword)))
  const hasBookingTool = enabledTools.some((tool) => tool.toolName === 'book_appointment')

  const warnings: string[] = []
  if ((knowledgeBases ?? []).length === 0) {
    warnings.push('No knowledge source has been added -- this AI Employee will only know what you tell it in this configuration.')
  }
  if (state.selectedChannels.length === 0) {
    warnings.push('No channels selected -- this AI Employee will only be reachable for testing until you connect a channel.')
  }
  if (mentionsAppointments && !hasBookingTool) {
    warnings.push('Appointment booking was mentioned, but the "Book appointment" tool isn\'t enabled yet -- add it in Tools if needed.')
  }

  return (
    <StepShell title="Review" description="Check everything looks right before deploying." onBack={onBack} onNext={onNext} nextLabel="Continue to deploy">
      {warnings.length > 0 && (
        <div className={styles.warnings}>
          {warnings.map((warning) => (
            <Alert key={warning} tone="warning">
              {warning}
            </Alert>
          ))}
        </div>
      )}

      <dl className={styles.summary}>
        <div className={styles.row}>
          <dt>AI Employee</dt>
          <dd>{state.agent!.name}</dd>
        </div>
        {state.role && (
          <div className={styles.row}>
            <dt>Role</dt>
            <dd>{state.role}</dd>
          </div>
        )}
        <div className={styles.row}>
          <dt>Goal</dt>
          <dd>{state.goal}</dd>
        </div>
        <div className={styles.row}>
          <dt>Responsibilities</dt>
          <dd>
            {state.responsibilities.length === 0 ? (
              '—'
            ) : (
              <ul className={styles.chipList}>
                {state.responsibilities.map((item) => (
                  <li key={item} className={styles.chip}>
                    {item}
                  </li>
                ))}
              </ul>
            )}
          </dd>
        </div>
        <div className={styles.row}>
          <dt>Knowledge</dt>
          <dd>{(knowledgeBases ?? []).length === 0 ? 'None selected' : `${knowledgeBases!.length} knowledge base(s) attached`}</dd>
        </div>
        <div className={styles.row}>
          <dt>Tools</dt>
          <dd>{enabledTools.length === 0 ? 'None enabled' : enabledTools.map((tool) => tool.toolName.replaceAll('_', ' ')).join(', ')}</dd>
        </div>
        <div className={styles.row}>
          <dt>Channels</dt>
          <dd>
            {state.selectedChannels.length === 0 ? (
              'None selected yet'
            ) : (
              <div className={styles.chipList}>
                {state.selectedChannels.map((channel) => (
                  <Badge key={channel}>{channel}</Badge>
                ))}
              </div>
            )}
          </dd>
        </div>
        <div className={styles.row}>
          <dt>Human handoff</dt>
          <dd>{guardrails?.transferToHumanEnabled === false ? 'Disabled' : 'Enabled'}</dd>
        </div>
      </dl>
    </StepShell>
  )
}
