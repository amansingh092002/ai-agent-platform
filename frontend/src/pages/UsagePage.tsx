import { useState } from 'react'
import { useCurrentOrganization } from '../hooks/useCurrentOrganization'
import { useAsync } from '../hooks/useAsync'
import { usageApi } from '../api/usage'
import { agentsApi } from '../api/agents'
import { PageHeader } from '../components/ui/PageHeader'
import { Card } from '../components/ui/Card'
import { AsyncBoundary } from '../components/ui/AsyncBoundary'
import { EmptyState } from '../components/ui/EmptyState'
import { Pagination } from '../components/ui/Pagination'
import { StatCard } from '../components/ui/StatCard'
import { Badge } from '../components/ui/Badge'
import { Input, Select } from '../components/ui/Input'
import { formatDateTime, formatNumber } from '../utils/formatters'
import styles from './UsagePage.module.css'
import statGridStyles from './DashboardOverviewPage.module.css'

export function UsagePage() {
  const { organizationId } = useCurrentOrganization()
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])

  const [agentId, setAgentId] = useState('')
  const [provider, setProvider] = useState('')
  const [model, setModel] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)

  const { data, isLoading, error, reload } = useAsync(
    () =>
      usageApi.get(organizationId!, {
        agentId: agentId || undefined,
        provider: provider || undefined,
        model: model || undefined,
        from: from ? new Date(from).toISOString() : undefined,
        to: to ? new Date(to).toISOString() : undefined,
        page,
        size: 20,
      }),
    [organizationId, agentId, provider, model, from, to, page],
  )

  function withPageReset<T>(setter: (value: T) => void) {
    return (value: T) => {
      setPage(0)
      setter(value)
    }
  }

  return (
    <div>
      <PageHeader title="Usage" description="LLM request and token usage across this organization's agents." />

      <Card className={styles.filters}>
        <div className={styles.filterRow}>
          <Select value={agentId} onChange={(e) => withPageReset(setAgentId)(e.target.value)}>
            <option value="">All agents</option>
            {agents?.map((agent) => (
              <option key={agent.id} value={agent.id}>
                {agent.name}
              </option>
            ))}
          </Select>
          <Select value={provider} onChange={(e) => withPageReset(setProvider)(e.target.value)}>
            <option value="">All providers</option>
            <option value="ANTHROPIC">Anthropic</option>
            <option value="OPENAI">OpenAI</option>
          </Select>
          <Input placeholder="Model (e.g. gpt-4)" value={model} onChange={(e) => withPageReset(setModel)(e.target.value)} />
          <Input type="date" value={from} onChange={(e) => withPageReset(setFrom)(e.target.value)} aria-label="From date" />
          <Input type="date" value={to} onChange={(e) => withPageReset(setTo)(e.target.value)} aria-label="To date" />
        </div>
      </Card>

      <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading usage...">
        {(usage) => (
          <div className={styles.stack}>
            <div className={statGridStyles.statGrid}>
              <StatCard label="Total requests" value={formatNumber(usage.totalRequests)} sublabel={`${formatNumber(usage.successfulRequests)} succeeded, ${formatNumber(usage.failedRequests)} failed`} />
              <StatCard label="Input tokens" value={formatNumber(usage.totalInputTokens)} />
              <StatCard label="Output tokens" value={formatNumber(usage.totalOutputTokens)} />
              <StatCard label="Total tokens" value={formatNumber(usage.totalTokens)} />
            </div>

            <div className={styles.breakdownGrid}>
              <Card title="Usage by agent">
                {usage.byAgent.length === 0 ? (
                  <p className={styles.emptyText}>No usage data available.</p>
                ) : (
                  <table className={styles.breakdownTable}>
                    <thead>
                      <tr>
                        <th>Agent ID</th>
                        <th>Requests</th>
                        <th>Tokens</th>
                      </tr>
                    </thead>
                    <tbody>
                      {usage.byAgent.map((row) => (
                        <tr key={row.agentId}>
                          <td className={styles.idCell}>{row.agentId}</td>
                          <td>{formatNumber(row.totalRequests)}</td>
                          <td>{formatNumber(row.totalTokens)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </Card>

              <Card title="Usage by provider / model">
                {usage.byProviderModel.length === 0 ? (
                  <p className={styles.emptyText}>No usage data available.</p>
                ) : (
                  <table className={styles.breakdownTable}>
                    <thead>
                      <tr>
                        <th>Provider</th>
                        <th>Model</th>
                        <th>Requests</th>
                        <th>Tokens</th>
                      </tr>
                    </thead>
                    <tbody>
                      {usage.byProviderModel.map((row) => (
                        <tr key={`${row.provider}-${row.model}`}>
                          <td>{row.provider}</td>
                          <td>{row.model}</td>
                          <td>{formatNumber(row.totalRequests)}</td>
                          <td>{formatNumber(row.totalTokens)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </Card>
            </div>

            <Card title="Raw usage records">
              {usage.records.content.length === 0 ? (
                <EmptyState title="No usage data available" description="Usage records will appear here once agents start handling requests." />
              ) : (
                <>
                  <div className={styles.tableScroll}>
                    <table className={styles.breakdownTable}>
                      <thead>
                        <tr>
                          <th>Agent ID</th>
                          <th>Provider</th>
                          <th>Model</th>
                          <th>Input</th>
                          <th>Output</th>
                          <th>Total</th>
                          <th>Status</th>
                          <th>Created</th>
                        </tr>
                      </thead>
                      <tbody>
                        {usage.records.content.map((record) => (
                          <tr key={record.id}>
                            <td className={styles.idCell}>{record.agentId}</td>
                            <td>{record.provider}</td>
                            <td>{record.model}</td>
                            <td>{formatNumber(record.inputTokens)}</td>
                            <td>{formatNumber(record.outputTokens)}</td>
                            <td>{formatNumber(record.totalTokens)}</td>
                            <td>
                              <Badge>{record.status}</Badge>
                            </td>
                            <td>{formatDateTime(record.createdAt)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <Pagination page={usage.records.page} totalPages={usage.records.totalPages} onPageChange={setPage} />
                </>
              )}
            </Card>
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}
