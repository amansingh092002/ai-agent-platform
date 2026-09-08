import { useNavigate } from 'react-router-dom'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Button } from '../../components/ui/Button'
import { StatusIndicator } from '../../components/ui/StatusIndicator'
import { AgentIcon } from '../../components/ui/icons'
import { formatDate } from '../../utils/formatters'
import type { AgentResponse, AgentStatus } from '../../types/agent'
import styles from './AgentListPage.module.css'

const STATUS_TONE: Record<AgentStatus, 'success' | 'neutral' | 'warning'> = {
  ACTIVE: 'success',
  INACTIVE: 'neutral',
  ARCHIVED: 'warning',
}

const STATUS_LABEL: Record<AgentStatus, string> = {
  ACTIVE: 'Active',
  INACTIVE: 'Inactive',
  ARCHIVED: 'Archived',
}

export function AgentListPage() {
  const { organizationId } = useCurrentOrganization()
  const navigate = useNavigate()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const { data: agents, isLoading, error, reload } = useAsync(() => agentsApi.list(organizationId!), [organizationId])

  const createPath = isClient ? `/organizations/${organizationId}/agents/build` : `/organizations/${organizationId}/agents/new`

  return (
    <div>
      <PageHeader
        title={isClient ? 'AI Workforce' : 'Agents'}
        description={
          isClient
            ? 'Build, manage, and monitor your AI employees.'
            : 'AI agents configured for this organization.'
        }
        actions={
          <Button onClick={() => navigate(createPath)}>{isClient ? 'Add an AI Employee' : 'Create agent'}</Button>
        }
      />

      <AsyncBoundary data={agents} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading agents...">
        {(agentList) =>
          agentList.length === 0 ? (
            <EmptyState
              icon={<AgentIcon width={22} height={22} />}
              title={isClient ? 'No AI Employees yet' : 'No AI agents yet'}
              description={
                isClient
                  ? 'Add your first AI Employee to start handling conversations, qualifying leads, and booking appointments.'
                  : 'Create your first agent to start handling conversations.'
              }
              action={<Button onClick={() => navigate(createPath)}>{isClient ? 'Add your first AI Employee' : 'Create your first agent'}</Button>}
            />
          ) : (
            <div className={styles.grid}>
              {agentList.map((agent) => (
                <AgentCard
                  key={agent.id}
                  agent={agent}
                  isClient={isClient}
                  onOpen={() => navigate(`/organizations/${organizationId}/agents/${agent.id}`)}
                />
              ))}
            </div>
          )
        }
      </AsyncBoundary>
    </div>
  )
}

function AgentCard({ agent, isClient, onOpen }: { agent: AgentResponse; isClient: boolean; onOpen: () => void }) {
  return (
    <button type="button" className={styles.card} onClick={onOpen}>
      <div className={styles.cardTop}>
        <span className={styles.avatar} data-status={agent.status}>
          <AgentIcon width={20} height={20} />
        </span>
        <StatusIndicator tone={STATUS_TONE[agent.status]}>{STATUS_LABEL[agent.status]}</StatusIndicator>
      </div>

      <h3 className={styles.cardName}>{agent.name}</h3>
      <p className={styles.cardDescription}>{agent.description || (isClient ? 'No purpose set yet' : 'No description')}</p>

      {!isClient && (
        <dl className={styles.cardMeta}>
          <div>
            <dt>Provider</dt>
            <dd>{agent.provider}</dd>
          </div>
          <div>
            <dt>Model</dt>
            <dd>{agent.model}</dd>
          </div>
        </dl>
      )}

      <div className={styles.cardFooter}>
        <span>Updated {formatDate(agent.updatedAt)}</span>
        <span className={styles.cardFooterAction}>Open →</span>
      </div>
    </button>
  )
}
