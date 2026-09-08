import { useAsync } from '../../../hooks/useAsync'
import { agentTemplatesApi } from '../../../api/agentTemplates'
import { AsyncBoundary } from '../../../components/ui/AsyncBoundary'
import { Card } from '../../../components/ui/Card'
import { Button } from '../../../components/ui/Button'
import type { AgentTemplate } from '../../../types/agentTemplate'
import { TEMPLATE_ICONS, suggestedResponsibilities, type BuilderState } from './builderState'
import styles from './Step1Template.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  update: (patch: Partial<BuilderState>) => void
  onNext: () => void
}

export function Step1Template({ organizationId, state, update, onNext }: Props) {
  const { data: templates, isLoading, error, reload } = useAsync(() => agentTemplatesApi.list(organizationId), [organizationId])

  function choose(template: AgentTemplate) {
    update({
      templateKey: template.key,
      template,
      name: state.name || template.suggestedAgentName,
      responsibilities: state.responsibilities.length > 0 ? state.responsibilities : suggestedResponsibilities(template),
    })
    onNext()
  }

  function startFromScratch() {
    update({ templateKey: 'SCRATCH', template: null })
    onNext()
  }

  return (
    <Card>
      <div className={styles.header}>
        <h2 className={styles.title}>Choose your AI Employee</h2>
        <p className={styles.description}>
          Start from a template built for a common role, or start from scratch and configure everything yourself.
        </p>
      </div>

      <AsyncBoundary data={templates} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading templates...">
        {(list) => (
          <div className={styles.grid}>
            {list.map((template) => {
              const Icon = TEMPLATE_ICONS[template.key]
              return (
                <button key={template.key} type="button" className={styles.card} onClick={() => choose(template)}>
                  <span className={styles.icon} aria-hidden="true">
                    <Icon width={22} height={22} />
                  </span>
                  <span className={styles.name}>{template.displayName}</span>
                  <p className={styles.templateDescription}>{template.description}</p>
                  {template.defaultWorkflowHints[0] && <p className={styles.outcome}>{template.defaultWorkflowHints[0]}</p>}
                </button>
              )
            })}
          </div>
        )}
      </AsyncBoundary>

      <div className={styles.scratchRow}>
        <Button type="button" variant="ghost" onClick={startFromScratch}>
          Start from scratch instead
        </Button>
      </div>
    </Card>
  )
}
