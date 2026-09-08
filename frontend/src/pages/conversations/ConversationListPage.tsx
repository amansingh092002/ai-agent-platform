import { useMemo, useState } from 'react'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { conversationsApi } from '../../api/conversations'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Input'
import { Input } from '../../components/ui/Input'
import { ConversationsTable } from '../../components/conversation/ConversationsTable'
import type { ConversationStatus } from '../../types/conversation'
import styles from './ConversationListPage.module.css'

export function ConversationListPage() {
  const { organizationId } = useCurrentOrganization()
  const { mode } = useUiMode()
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const agentNameById = useMemo(
    () => Object.fromEntries((agents ?? []).map((agent) => [agent.id, agent.name])),
    [agents],
  )

  const [agentId, setAgentId] = useState('')
  const [status, setStatus] = useState<ConversationStatus | ''>('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(0)

  const { data, isLoading, error, reload } = useAsync(
    () =>
      conversationsApi.list(organizationId!, {
        agentId: agentId || undefined,
        status: status || undefined,
        from: from ? new Date(from).toISOString() : undefined,
        to: to ? new Date(to).toISOString() : undefined,
        page,
        size: 20,
      }),
    [organizationId, agentId, status, from, to, page],
  )

  function resetPageAnd<T>(setter: (value: T) => void) {
    return (value: T) => {
      setPage(0)
      setter(value)
    }
  }

  return (
    <div>
      <PageHeader
        title="Conversations"
        description={
          mode === 'client'
            ? 'Every conversation your AI Employees have had with customers.'
            : "Read-only history of every conversation your agents have had."
        }
      />

      <Card className={styles.filters}>
        <div className={styles.filterRow}>
          <Select value={agentId} onChange={(e) => resetPageAnd(setAgentId)(e.target.value)}>
            <option value="">All agents</option>
            {agents?.map((agent) => (
              <option key={agent.id} value={agent.id}>
                {agent.name}
              </option>
            ))}
          </Select>

          <Select value={status} onChange={(e) => resetPageAnd(setStatus)(e.target.value as ConversationStatus | '')}>
            <option value="">All statuses</option>
            <option value="ACTIVE">Active</option>
            <option value="CLOSED">Closed</option>
          </Select>

          <Input type="date" value={from} onChange={(e) => resetPageAnd(setFrom)(e.target.value)} aria-label="From date" />
          <Input type="date" value={to} onChange={(e) => resetPageAnd(setTo)(e.target.value)} aria-label="To date" />
        </div>
      </Card>

      <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading conversations...">
        {(result) => (
          <Card>
            {result.content.length === 0 ? (
              <EmptyState
                title="No conversations yet"
                description={
                  mode === 'client'
                    ? 'Conversations will appear here once customers start chatting with your AI Employees.'
                    : 'Conversations will appear here once your agents start talking with visitors.'
                }
              />
            ) : (
              <>
                <ConversationsTable
                  organizationId={organizationId!}
                  conversations={result.content}
                  showAgentColumn
                  mode={mode}
                  agentNameById={agentNameById}
                />
                <Pagination page={result.page} totalPages={result.totalPages} onPageChange={setPage} />
              </>
            )}
          </Card>
        )}
      </AsyncBoundary>
    </div>
  )
}
