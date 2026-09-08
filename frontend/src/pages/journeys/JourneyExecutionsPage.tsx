import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { journeysApi } from '../../api/journeys'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { formatDate } from '../../utils/formatters'
import styles from './Journeys.module.css'

const STATUS_TONE: Record<string, 'neutral' | 'success' | 'warning' | 'danger' | 'info'> = {
  PENDING: 'neutral',
  PROCESSING: 'info',
  COMPLETED: 'success',
  CANCELED: 'neutral',
  EXPIRED: 'warning',
  FAILED: 'danger',
}

/** Section 46's Journey Execution list -- customer, stage, next action, status. */
export function JourneyExecutionsPage() {
  const { organizationId } = useCurrentOrganization()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const { data: executions, isLoading, error, reload } = useAsync(() => journeysApi.listExecutions(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader
        title={isClient ? 'Follow-up Activity' : 'Journey Executions'}
        description={
          isClient
            ? 'Every customer currently moving through -- or finished with -- an automated follow-up.'
            : 'Every customer currently moving through -- or finished with -- an automated journey.'
        }
      />

      <AsyncBoundary data={executions} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading executions...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No journey executions yet" description="Executions start automatically when a trigger event (like a new lead) fires." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Stage</th>
                      <th>Source</th>
                      <th>Primary channel</th>
                      <th>Status</th>
                      {!isClient && <th>Next run</th>}
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((execution) => (
                      <tr key={execution.id}>
                        <td>{execution.stage.replaceAll('_', ' ')}</td>
                        <td>{execution.sourceChannel}</td>
                        <td>{execution.primaryChannel}</td>
                        <td>
                          <Badge tone={STATUS_TONE[execution.status] ?? 'neutral'}>{execution.status}</Badge>
                        </td>
                        {!isClient && <td>{execution.nextRunAt ? formatDate(execution.nextRunAt) : '--'}</td>}
                        <td>
                          <Link to={`/organizations/${organizationId}/journeys/executions/${execution.id}`}>Open</Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Card>
          )
        }
      </AsyncBoundary>
    </div>
  )
}
