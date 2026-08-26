import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Tabs } from '../../components/ui/Tabs'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { formatDateTime } from '../../utils/formatters'
import { toFriendlyError } from '../../utils/errors'
import { AgentConfigurationTab } from './AgentConfigurationTab'
import { AgentKnowledgeBasesTab } from './AgentKnowledgeBasesTab'
import { AgentToolsTab } from './AgentToolsTab'
import { AgentMemoryTab } from './AgentMemoryTab'
import { AgentUsageTab } from './AgentUsageTab'
import { AgentConversationsTab } from './AgentConversationsTab'
import { AgentWidgetTab } from './AgentWidgetTab'
import { AgentGuardrailsTab } from './AgentGuardrailsTab'
import { AgentModelRoutingTab } from './AgentModelRoutingTab'
import type { AgentStatus } from '../../types/agent'
import styles from './AgentDetailPage.module.css'

const TABS = [
  { key: 'overview', label: 'Overview' },
  { key: 'configuration', label: 'Configuration' },
  { key: 'model-routing', label: 'Model Routing' },
  { key: 'knowledge', label: 'Knowledge Bases' },
  { key: 'tools', label: 'Tools' },
  { key: 'memory', label: 'Memory' },
  { key: 'guardrails', label: 'Guardrails' },
  { key: 'usage', label: 'Usage' },
  { key: 'conversations', label: 'Conversations' },
  { key: 'widget', label: 'Widget' },
]

export function AgentDetailPage() {
  const { organizationId, agentId } = useParams<{ organizationId: string; agentId: string }>()
  const navigate = useNavigate()
  const [activeTab, setActiveTab] = useState('overview')
  const { data: agent, isLoading, error, reload } = useAsync(
    () => agentsApi.get(organizationId!, agentId!),
    [organizationId, agentId],
  )

  return (
    <div>
      <PageHeader title={agent?.name ?? 'Agent'} description={agent?.description ?? undefined} />

      <AsyncBoundary data={agent} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading agent...">
        {(currentAgent) => (
          <div>
            <Tabs tabs={TABS} activeKey={activeTab} onChange={setActiveTab} />

            {activeTab === 'overview' && (
              <OverviewTab
                organizationId={organizationId!}
                agent={currentAgent}
                onChanged={reload}
                onArchived={() => navigate(`/organizations/${organizationId}/agents`)}
              />
            )}
            {activeTab === 'configuration' && (
              <AgentConfigurationTab organizationId={organizationId!} agent={currentAgent} onSaved={reload} />
            )}
            {activeTab === 'model-routing' && (
              <AgentModelRoutingTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {activeTab === 'knowledge' && (
              <AgentKnowledgeBasesTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {activeTab === 'tools' && <AgentToolsTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {activeTab === 'memory' && <AgentMemoryTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {activeTab === 'guardrails' && <AgentGuardrailsTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {activeTab === 'usage' && <AgentUsageTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {activeTab === 'conversations' && (
              <AgentConversationsTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {activeTab === 'widget' && (
              <AgentWidgetTab organizationId={organizationId!} agentId={currentAgent.id} agentStatus={currentAgent.status} />
            )}
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}

function OverviewTab({
  organizationId,
  agent,
  onChanged,
  onArchived,
}: {
  organizationId: string
  agent: import('../../types/agent').AgentResponse
  onChanged: () => void
  onArchived: () => void
}) {
  const [isUpdating, setIsUpdating] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  async function handleStatusChange(status: AgentStatus) {
    setActionError(null)
    setIsUpdating(true)
    try {
      await agentsApi.updateStatus(organizationId, agent.id, { status })
      onChanged()
    } catch (error) {
      setActionError(toFriendlyError(error).message)
    } finally {
      setIsUpdating(false)
    }
  }

  async function handleArchive() {
    if (!window.confirm('Archive this agent? It will stop accepting chat requests.')) {
      return
    }
    setActionError(null)
    setIsUpdating(true)
    try {
      await agentsApi.archive(organizationId, agent.id)
      onArchived()
    } catch (error) {
      setActionError(toFriendlyError(error).message)
      setIsUpdating(false)
    }
  }

  return (
    <Card
      title="Overview"
      actions={
        <div className={styles.actions}>
          {agent.status !== 'ACTIVE' && agent.status !== 'ARCHIVED' && (
            <Button variant="secondary" disabled={isUpdating} onClick={() => handleStatusChange('ACTIVE')}>
              Activate
            </Button>
          )}
          {agent.status === 'ACTIVE' && (
            <Button variant="secondary" disabled={isUpdating} onClick={() => handleStatusChange('INACTIVE')}>
              Deactivate
            </Button>
          )}
          {agent.status !== 'ARCHIVED' && (
            <Button variant="danger" disabled={isUpdating} onClick={handleArchive}>
              Archive
            </Button>
          )}
        </div>
      }
    >
      {actionError && <p style={{ color: 'var(--color-danger)', marginBottom: 'var(--space-4)' }}>{actionError}</p>}

      <div className={styles.overviewGrid}>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Status</span>
          <span className={styles.overviewValue}>
            <Badge>{agent.status}</Badge>
          </span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Provider</span>
          <span className={styles.overviewValue}>{agent.provider}</span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Model</span>
          <span className={styles.overviewValue}>{agent.model}</span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Max tokens</span>
          <span className={styles.overviewValue}>{agent.maxTokens}</span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Model routing</span>
          <span className={styles.overviewValue}>{agent.modelRoutingMode === 'AUTO' ? 'Automatic' : 'Fixed'}</span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Created</span>
          <span className={styles.overviewValue}>{formatDateTime(agent.createdAt)}</span>
        </div>
        <div className={styles.overviewItem}>
          <span className={styles.overviewLabel}>Updated</span>
          <span className={styles.overviewValue}>{formatDateTime(agent.updatedAt)}</span>
        </div>
      </div>
    </Card>
  )
}
