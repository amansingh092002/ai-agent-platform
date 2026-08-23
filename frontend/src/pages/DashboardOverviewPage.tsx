import { useCurrentOrganization } from '../hooks/useCurrentOrganization'
import { useAsync } from '../hooks/useAsync'
import { dashboardApi } from '../api/dashboard'
import { PageHeader } from '../components/ui/PageHeader'
import { AsyncBoundary } from '../components/ui/AsyncBoundary'
import { StatCard } from '../components/ui/StatCard'
import { Card } from '../components/ui/Card'
import { Badge } from '../components/ui/Badge'
import { formatCompactNumber, formatNumber, formatPercent } from '../utils/formatters'
import styles from './DashboardOverviewPage.module.css'

export function DashboardOverviewPage() {
  const { organizationId } = useCurrentOrganization()
  const { data, isLoading, error, reload } = useAsync(
    () => dashboardApi.overview(organizationId!),
    [organizationId],
  )

  return (
    <div>
      <PageHeader title="Overview" description="A snapshot of this organization's agents, conversations, and usage." />

      <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading overview...">
        {(overview) => {
          const requestPercent =
            overview.monthlyRequestLimit != null
              ? formatPercent(overview.currentMonthRequestUsage, overview.monthlyRequestLimit)
              : undefined
          const tokenPercent =
            overview.monthlyTokenLimit != null
              ? formatPercent(overview.currentMonthTokenUsage, overview.monthlyTokenLimit)
              : undefined

          return (
            <div className={styles.wrapper}>
              <Card
                title={overview.organization.name}
                actions={<Badge>{overview.currentUserRole}</Badge>}
              >
                <p className={styles.orgMeta}>
                  Slug: <code>{overview.organization.slug}</code> &middot; Status: <Badge>{overview.organization.status}</Badge>
                </p>
              </Card>

              <div className={styles.statGrid}>
                <StatCard label="Agents" value={formatNumber(overview.totalAgents)} sublabel={`${overview.activeAgents} active`} />
                <StatCard label="Conversations" value={formatNumber(overview.totalConversations)} sublabel="All time" />
                <StatCard
                  label="Requests this month"
                  value={
                    overview.monthlyRequestLimit != null
                      ? `${formatNumber(overview.currentMonthRequestUsage)} / ${formatNumber(overview.monthlyRequestLimit)}`
                      : formatNumber(overview.currentMonthRequestUsage)
                  }
                  sublabel={requestPercent !== undefined ? `${requestPercent}% of monthly quota` : 'No quota configured'}
                  progressPercent={requestPercent}
                />
                <StatCard
                  label="Tokens this month"
                  value={
                    overview.monthlyTokenLimit != null
                      ? `${formatCompactNumber(overview.currentMonthTokenUsage)} / ${formatCompactNumber(overview.monthlyTokenLimit)}`
                      : formatCompactNumber(overview.currentMonthTokenUsage)
                  }
                  sublabel={tokenPercent !== undefined ? `${tokenPercent}% of monthly quota` : 'No quota configured'}
                  progressPercent={tokenPercent}
                />
              </div>
            </div>
          )
        }}
      </AsyncBoundary>
    </div>
  )
}
