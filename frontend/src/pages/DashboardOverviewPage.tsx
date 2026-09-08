import { Link } from 'react-router-dom'
import { useCurrentOrganization } from '../hooks/useCurrentOrganization'
import { useAsync } from '../hooks/useAsync'
import { useUiMode } from '../context/UiModeContext'
import { dashboardApi } from '../api/dashboard'
import { approvalsApi } from '../api/approvals'
import { customersApi } from '../api/customers'
import { PageHeader } from '../components/ui/PageHeader'
import { AsyncBoundary } from '../components/ui/AsyncBoundary'
import { StatCard } from '../components/ui/StatCard'
import { Card } from '../components/ui/Card'
import { Badge } from '../components/ui/Badge'
import { Button } from '../components/ui/Button'
import { StatusIndicator } from '../components/ui/StatusIndicator'
import { EmptyState } from '../components/ui/EmptyState'
import { Spinner } from '../components/ui/Spinner'
import { AgentIcon, ApprovalIcon, CheckCircleIcon } from '../components/ui/icons'
import { formatCompactNumber, formatNumber, formatPercent, formatDate } from '../utils/formatters'
import type { ApprovalSummaryResponse } from '../types/approval'
import styles from './DashboardOverviewPage.module.css'

export function DashboardOverviewPage() {
  const { organizationId } = useCurrentOrganization()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const { data: overview, isLoading, error, reload } = useAsync(() => dashboardApi.overview(organizationId!), [organizationId])
  const { data: customers } = useAsync(() => customersApi.list(organizationId!), [organizationId])
  const {
    data: pendingApprovals,
    isLoading: isApprovalsLoading,
    error: approvalsError,
  } = useAsync(() => approvalsApi.list(organizationId!, 'PENDING'), [organizationId])

  return (
    <div>
      <PageHeader
        title="Overview"
        description={
          isClient
            ? "What's happening with your AI workforce right now."
            : "A snapshot of this organization's agents, conversations, and usage."
        }
      />

      <AsyncBoundary data={overview} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading overview...">
        {(data) => {
          const requestPercent =
            data.monthlyRequestLimit != null ? formatPercent(data.currentMonthRequestUsage, data.monthlyRequestLimit) : undefined
          const tokenPercent =
            data.monthlyTokenLimit != null ? formatPercent(data.currentMonthTokenUsage, data.monthlyTokenLimit) : undefined

          return (
            <div className={styles.wrapper}>
              <section className={styles.hero}>
                <div className={styles.heroIdentity}>
                  <span className={styles.heroIcon} aria-hidden="true">
                    <AgentIcon width={22} height={22} />
                  </span>
                  <div>
                    <p className={styles.heroEyebrow}>{isClient ? 'Your AI Workforce' : 'Organization'}</p>
                    <h2 className={styles.heroTitle}>{data.organization.name}</h2>
                    {isClient ? (
                      <p className={styles.heroMeta}>
                        <StatusIndicator tone={data.organization.status === 'ACTIVE' ? 'success' : 'neutral'}>
                          {data.organization.status === 'ACTIVE' ? 'Active' : data.organization.status}
                        </StatusIndicator>
                      </p>
                    ) : (
                      <p className={styles.heroMeta}>
                        Slug: <code>{data.organization.slug}</code> &middot; Status: <Badge>{data.organization.status}</Badge>
                      </p>
                    )}
                  </div>
                </div>
                <div className={styles.heroDivider} aria-hidden="true" />
                <div className={styles.heroStat}>
                  <span className={styles.heroStatValue}>
                    {data.activeAgents}
                    <span className={styles.heroStatValueMuted}>/{data.totalAgents}</span>
                  </span>
                  <span className={styles.heroStatLabel}>{isClient ? 'AI Employees active' : 'Agents active'}</span>
                </div>
                <div className={styles.heroBadge}>
                  <Badge>{data.currentUserRole}</Badge>
                </div>
              </section>

              {data.totalAgents === 0 && (
                <div className={styles.nudge}>
                  <span className={styles.nudgeIcon} aria-hidden="true">
                    <AgentIcon width={26} height={26} />
                  </span>
                  <div className={styles.nudgeContent}>
                    <div>
                      <p className={styles.nudgeTitle}>{isClient ? 'Build your first AI Employee' : 'Create your first agent'}</p>
                      <p className={styles.nudgeDescription}>
                        {isClient
                          ? 'Add an AI Employee to start handling conversations, qualifying leads, and booking appointments automatically.'
                          : 'Agents are what power every conversation in this organization. Create one to get started.'}
                      </p>
                    </div>
                    <Link to={`/organizations/${organizationId}/agents`}>
                      <Button>{isClient ? 'Add AI Employee' : 'Create agent'}</Button>
                    </Link>
                  </div>
                </div>
              )}

              <div className={styles.mainGrid}>
                <div className={styles.statGrid}>
                  <StatCard
                    label={isClient ? 'AI Employees' : 'Agents'}
                    value={formatNumber(data.totalAgents)}
                    sublabel={`${data.activeAgents} active`}
                  />
                  <StatCard label="Conversations" value={formatNumber(data.totalConversations)} sublabel="All time" />
                  <StatCard label={isClient ? 'Leads & customers' : 'Customers'} value={formatNumber(customers?.length ?? 0)} sublabel="Captured to date" />
                  {!isClient && (
                    <>
                      <StatCard
                        label="Requests this month"
                        value={
                          data.monthlyRequestLimit != null
                            ? `${formatNumber(data.currentMonthRequestUsage)} / ${formatNumber(data.monthlyRequestLimit)}`
                            : formatNumber(data.currentMonthRequestUsage)
                        }
                        sublabel={requestPercent !== undefined ? `${requestPercent}% of monthly quota` : 'No quota configured'}
                        progressPercent={requestPercent}
                      />
                      <StatCard
                        label="Tokens this month"
                        value={
                          data.monthlyTokenLimit != null
                            ? `${formatCompactNumber(data.currentMonthTokenUsage)} / ${formatCompactNumber(data.monthlyTokenLimit)}`
                            : formatCompactNumber(data.currentMonthTokenUsage)
                        }
                        sublabel={tokenPercent !== undefined ? `${tokenPercent}% of monthly quota` : 'No quota configured'}
                        progressPercent={tokenPercent}
                      />
                    </>
                  )}
                </div>

                <Card title="Needs your attention" className={styles.attentionCard}>
                  {isApprovalsLoading && <Spinner label="Checking..." />}
                  {!isApprovalsLoading && approvalsError && (
                    <EmptyState tone="error" title="Couldn't load approvals" description={approvalsError.message} />
                  )}
                  {!isApprovalsLoading && !approvalsError && pendingApprovals && (
                    <AttentionList organizationId={organizationId!} pendingApprovals={pendingApprovals} />
                  )}
                </Card>
              </div>
            </div>
          )
        }}
      </AsyncBoundary>
    </div>
  )
}

function AttentionList({ organizationId, pendingApprovals }: { organizationId: string; pendingApprovals: ApprovalSummaryResponse[] }) {
  if (pendingApprovals.length === 0) {
    return (
      <div className={styles.allCaughtUp}>
        <CheckCircleIcon width={22} height={22} className={styles.allCaughtUpIcon} aria-hidden="true" />
        <div>
          <p className={styles.allCaughtUpTitle}>All caught up</p>
          <p className={styles.allCaughtUpDescription}>Nothing is waiting for your review right now.</p>
        </div>
      </div>
    )
  }

  const visible = pendingApprovals.slice(0, 5)

  return (
    <div className={styles.attentionList}>
      {visible.map((approval) => (
        <Link key={approval.id} to={`/organizations/${organizationId}/approvals`} className={styles.attentionItem}>
          <span className={styles.attentionIcon} aria-hidden="true">
            <ApprovalIcon width={16} height={16} />
          </span>
          <span className={styles.attentionText}>
            <span className={styles.attentionAction}>{approval.toolName}</span> is waiting for approval
          </span>
          <span className={styles.attentionTime}>{formatDate(approval.requestedAt)}</span>
        </Link>
      ))}
      <Link to={`/organizations/${organizationId}/approvals`} className={styles.attentionViewAll}>
        View all {pendingApprovals.length} pending {pendingApprovals.length === 1 ? 'approval' : 'approvals'} →
      </Link>
    </div>
  )
}
