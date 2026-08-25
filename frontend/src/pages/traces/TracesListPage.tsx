import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { tracesApi } from '../../api/traces'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Badge } from '../../components/ui/Badge'
import { formatDateTime } from '../../utils/formatters'
import styles from './TracesListPage.module.css'

const STATUS_TONE: Record<string, 'success' | 'warning' | 'danger' | 'info' | 'neutral'> = {
  COMPLETED: 'success',
  RUNNING: 'info',
  APPROVAL_PAUSED: 'warning',
  FAILED: 'danger',
  CANCELED: 'neutral',
}

/** Execution trace list -- see TraceController/AgentTrace's Javadoc. Every row here already went through a real AgentRuntime execution (chat, voice turn, evaluation case, or replay); this page never shows anything synthetic. */
export function TracesListPage() {
  const { organizationId } = useCurrentOrganization()
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const { data: traces, isLoading, error, reload } = useAsync(() => tracesApi.list(organizationId!), [organizationId])

  function agentName(agentId: string): string {
    return agents?.find((agent) => agent.id === agentId)?.name ?? agentId
  }

  return (
    <div>
      <PageHeader title="Traces" description="Step-by-step execution history for every agent conversation, tool call, and evaluation run." />

      <AsyncBoundary data={traces} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading traces...">
        {(items) =>
          items.length === 0 ? (
            <EmptyState title="No traces yet" description="Traces appear here as soon as an agent handles a conversation." />
          ) : (
            <Card>
              <div style={{ overflowX: 'auto' }}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Started</th>
                      <th>Agent</th>
                      <th>Channel</th>
                      <th>Type</th>
                      <th>Status</th>
                      <th>Duration</th>
                      <th>Tokens</th>
                      <th>Est. cost</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((trace) => (
                      <tr key={trace.id}>
                        <td>{formatDateTime(trace.startedAt)}</td>
                        <td>{agentName(trace.agentId)}</td>
                        <td>{trace.channel}</td>
                        <td>{trace.executionType}</td>
                        <td>
                          <Badge tone={STATUS_TONE[trace.status] ?? 'neutral'}>{trace.status.replace('_', ' ')}</Badge>
                        </td>
                        <td>{trace.durationMs !== null ? `${trace.durationMs}ms` : '-'}</td>
                        <td>{trace.totalTokens ?? '-'}</td>
                        <td>{trace.estimatedCostUsd ? `$${trace.estimatedCostUsd}` : trace.costEstimated ? '-' : 'unknown'}</td>
                        <td>
                          <Link to={`/organizations/${organizationId}/traces/${trace.id}`}>View</Link>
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
