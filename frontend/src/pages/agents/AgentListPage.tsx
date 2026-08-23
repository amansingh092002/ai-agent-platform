import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { formatDate } from '../../utils/formatters'
import styles from './AgentListPage.module.css'

export function AgentListPage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const { data: agents, isLoading, error, reload } = useAsync(() => agentsApi.list(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader
        title="Agents"
        description="AI agents configured for this organization."
        actions={<Button onClick={() => navigate(`/organizations/${organizationId}/agents/new`)}>Create agent</Button>}
      />

      <AsyncBoundary data={agents} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading agents...">
        {(agentList) =>
          agentList.length === 0 ? (
            <EmptyState
              title="No AI agents yet"
              description="Create your first agent to start handling conversations."
              action={<Button onClick={() => navigate(`/organizations/${organizationId}/agents/new`)}>Create your first agent</Button>}
            />
          ) : (
            <Card>
              <div className={styles.tableScroll}>
                <table className={styles.table}>
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>Description</th>
                      <th>Provider</th>
                      <th>Model</th>
                      <th>Status</th>
                      <th>Updated</th>
                    </tr>
                  </thead>
                  <tbody>
                    {agentList.map((agent) => (
                      <tr
                        key={agent.id}
                        className={styles.row}
                        onClick={() => navigate(`/organizations/${organizationId}/agents/${agent.id}`)}
                      >
                        <td className={styles.nameCell}>{agent.name}</td>
                        <td className={styles.descriptionCell}>{agent.description || '--'}</td>
                        <td>{agent.provider}</td>
                        <td>{agent.model}</td>
                        <td>
                          <Badge>{agent.status}</Badge>
                        </td>
                        <td>{formatDate(agent.updatedAt)}</td>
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
