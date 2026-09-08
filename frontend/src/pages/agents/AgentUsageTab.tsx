import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { agentsApi } from '../../api/agents'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { StatCard } from '../../components/ui/StatCard'
import { formatNumber } from '../../utils/formatters'
import styles from '../DashboardOverviewPage.module.css'

export function AgentUsageTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { mode } = useUiMode()
  const { data, isLoading, error, reload } = useAsync(() => agentsApi.stats(organizationId, agentId), [organizationId, agentId])

  return (
    <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading performance...">
      {(stats) => (
        <div className={styles.statGrid}>
          <StatCard label="Conversations" value={formatNumber(stats.totalConversations)} sublabel={`${formatNumber(stats.activeConversations)} active`} />
          <StatCard label="Messages" value={formatNumber(stats.totalMessages)} />
          {mode !== 'client' && (
            <>
              <StatCard label="Tokens" value={formatNumber(stats.totalTokens)} />
              <StatCard
                label="LLM requests"
                value={formatNumber(stats.successfulRequests + stats.failedRequests)}
                sublabel={`${formatNumber(stats.successfulRequests)} succeeded, ${formatNumber(stats.failedRequests)} failed`}
              />
            </>
          )}
        </div>
      )}
    </AsyncBoundary>
  )
}
