import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { conversationsApi } from '../../api/conversations'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Pagination } from '../../components/ui/Pagination'
import { ConversationsTable } from '../../components/conversation/ConversationsTable'

export function AgentConversationsTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const [page, setPage] = useState(0)
  const { mode } = useUiMode()
  const { data, isLoading, error, reload } = useAsync(
    () => conversationsApi.list(organizationId, { agentId, page, size: 20 }),
    [organizationId, agentId, page],
  )

  return (
    <Card title={mode === 'client' ? 'Activity' : 'Conversations'}>
      <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading conversations...">
        {(result) =>
          result.content.length === 0 ? (
            <EmptyState title="No conversations yet" description="Conversations with this agent will appear here." />
          ) : (
            <>
              <ConversationsTable organizationId={organizationId} conversations={result.content} mode={mode} />
              <Pagination page={result.page} totalPages={result.totalPages} onPageChange={setPage} />
            </>
          )
        }
      </AsyncBoundary>
    </Card>
  )
}
