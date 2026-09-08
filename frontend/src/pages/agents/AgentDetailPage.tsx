import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { agentsApi } from '../../api/agents'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Tabs } from '../../components/ui/Tabs'
import { Card } from '../../components/ui/Card'
import { SectionHeader } from '../../components/ui/SectionHeader'
import { Button } from '../../components/ui/Button'
import { StatusIndicator } from '../../components/ui/StatusIndicator'
import { Breadcrumb } from '../../components/ui/Breadcrumb'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { Alert } from '../../components/ui/Alert'
import { AgentIcon } from '../../components/ui/icons'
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
import type { AgentResponse, AgentStatus } from '../../types/agent'
import styles from './AgentDetailPage.module.css'

const ADMIN_TABS = [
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

/**
 * Client mode keeps only tabs that are already business-readable as-is (see each tab's own
 * inspection notes): Overview (simplified), Knowledge, Tools ("Actions"), Guardrails ("Safety" --
 * already plain-language, no policy-engine internals), Conversations ("Activity"), Usage
 * ("Performance", raw token/request counts hidden). Configuration (raw system prompt/temperature),
 * Model Routing (router internals), Memory (embedding-adjacent), and Widget (embed/technical) stay
 * Admin-only, matching section 21's explicit "Model Routing -> hidden" instruction.
 */
const CLIENT_TABS = [
  { key: 'overview', label: 'Overview' },
  { key: 'knowledge', label: 'Knowledge' },
  { key: 'tools', label: 'Actions' },
  { key: 'guardrails', label: 'Safety' },
  { key: 'usage', label: 'Performance' },
  { key: 'conversations', label: 'Activity' },
]

const STATUS_TONE: Record<AgentStatus, 'success' | 'neutral' | 'warning'> = {
  ACTIVE: 'success',
  INACTIVE: 'neutral',
  ARCHIVED: 'warning',
}

export function AgentDetailPage() {
  const { organizationId, agentId } = useParams<{ organizationId: string; agentId: string }>()
  const navigate = useNavigate()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const [activeTab, setActiveTab] = useState('overview')
  const [isUpdating, setIsUpdating] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [isArchiveConfirmOpen, setIsArchiveConfirmOpen] = useState(false)
  const { data: agent, isLoading, error, reload } = useAsync(
    () => agentsApi.get(organizationId!, agentId!),
    [organizationId, agentId],
  )

  const tabs = isClient ? CLIENT_TABS : ADMIN_TABS
  const effectiveTab = tabs.some((tab) => tab.key === activeTab) ? activeTab : 'overview'

  async function handleStatusChange(status: AgentStatus) {
    setActionError(null)
    setIsUpdating(true)
    try {
      await agentsApi.updateStatus(organizationId!, agentId!, { status })
      reload()
    } catch (error) {
      setActionError(toFriendlyError(error).message)
    } finally {
      setIsUpdating(false)
    }
  }

  async function handleArchive() {
    setActionError(null)
    try {
      await agentsApi.archive(organizationId!, agentId!)
      navigate(`/organizations/${organizationId}/agents`)
    } catch (error) {
      setActionError(toFriendlyError(error).message)
    } finally {
      setIsArchiveConfirmOpen(false)
    }
  }

  return (
    <div>
      <div className={styles.breadcrumbRow}>
        <Breadcrumb
          items={[{ label: isClient ? 'AI Employees' : 'Agents', to: `/organizations/${organizationId}/agents` }, { label: agent?.name ?? '...' }]}
        />
      </div>

      <AsyncBoundary data={agent} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading agent...">
        {(currentAgent) => (
          <div className={styles.stack}>
            <section className={styles.hero}>
              <span className={styles.heroIcon} data-status={currentAgent.status} aria-hidden="true">
                <AgentIcon width={24} height={24} />
              </span>
              <div className={styles.heroBody}>
                <div className={styles.heroTitleRow}>
                  <h1 className={styles.heroName}>{currentAgent.name}</h1>
                  <StatusIndicator tone={STATUS_TONE[currentAgent.status]}>{statusLabel(currentAgent.status)}</StatusIndicator>
                </div>
                <p className={styles.heroPurpose}>
                  {currentAgent.description || (isClient ? 'No purpose set yet -- describe what this AI Employee handles.' : 'No description set.')}
                </p>
              </div>
              <div className={styles.heroActions}>
                {currentAgent.status !== 'ACTIVE' && currentAgent.status !== 'ARCHIVED' && (
                  <Button variant="secondary" disabled={isUpdating} onClick={() => handleStatusChange('ACTIVE')}>
                    Activate
                  </Button>
                )}
                {currentAgent.status === 'ACTIVE' && (
                  <Button variant="secondary" disabled={isUpdating} onClick={() => handleStatusChange('INACTIVE')}>
                    Deactivate
                  </Button>
                )}
                {currentAgent.status !== 'ARCHIVED' && (
                  <Button variant="danger" disabled={isUpdating} onClick={() => setIsArchiveConfirmOpen(true)}>
                    Archive
                  </Button>
                )}
              </div>
            </section>

            {actionError && (
              <div className={styles.actionError}>
                <Alert tone="danger">{actionError}</Alert>
              </div>
            )}

            {isArchiveConfirmOpen && (
              <ConfirmDialog
                title="Archive agent"
                description="Archive this agent? It will stop accepting chat requests."
                confirmLabel="Archive"
                tone="danger"
                onConfirm={handleArchive}
                onCancel={() => setIsArchiveConfirmOpen(false)}
              />
            )}

            <Tabs tabs={tabs} activeKey={effectiveTab} onChange={setActiveTab} />

            {effectiveTab === 'overview' && <OverviewTab agent={currentAgent} isClient={isClient} />}
            {effectiveTab === 'configuration' && (
              <AgentConfigurationTab organizationId={organizationId!} agent={currentAgent} onSaved={reload} />
            )}
            {effectiveTab === 'model-routing' && (
              <AgentModelRoutingTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {effectiveTab === 'knowledge' && (
              <AgentKnowledgeBasesTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {effectiveTab === 'tools' && <AgentToolsTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {effectiveTab === 'memory' && <AgentMemoryTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {effectiveTab === 'guardrails' && <AgentGuardrailsTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {effectiveTab === 'usage' && <AgentUsageTab organizationId={organizationId!} agentId={currentAgent.id} />}
            {effectiveTab === 'conversations' && (
              <AgentConversationsTab organizationId={organizationId!} agentId={currentAgent.id} />
            )}
            {effectiveTab === 'widget' && (
              <AgentWidgetTab organizationId={organizationId!} agentId={currentAgent.id} agentStatus={currentAgent.status} />
            )}
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}

function statusLabel(status: AgentStatus): string {
  return status === 'ACTIVE' ? 'Active' : status === 'INACTIVE' ? 'Inactive' : 'Archived'
}

function OverviewTab({ agent, isClient }: { agent: AgentResponse; isClient: boolean }) {
  return (
    <div className={styles.overviewStack}>
      <Card>
        <SectionHeader title="Identity" description="What this AI Employee is and when it was set up." />
        <div className={styles.overviewGrid}>
          <div className={styles.overviewItem}>
            <span className={styles.overviewLabel}>Created</span>
            <span className={styles.overviewValue}>{formatDateTime(agent.createdAt)}</span>
          </div>
          <div className={styles.overviewItem}>
            <span className={styles.overviewLabel}>Last updated</span>
            <span className={styles.overviewValue}>{formatDateTime(agent.updatedAt)}</span>
          </div>
        </div>
      </Card>

      <Card>
        <SectionHeader
          title="Behavior"
          description={isClient ? 'How this AI Employee thinks and responds.' : 'Model and routing configuration.'}
        />
        <div className={styles.overviewGrid}>
          {!isClient && (
            <>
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
            </>
          )}
          <div className={styles.overviewItem}>
            <span className={styles.overviewLabel}>{isClient ? 'AI model' : 'Model routing'}</span>
            <span className={styles.overviewValue}>{agent.modelRoutingMode === 'AUTO' ? 'Automatic' : 'Fixed'}</span>
          </div>
        </div>
      </Card>
    </div>
  )
}
