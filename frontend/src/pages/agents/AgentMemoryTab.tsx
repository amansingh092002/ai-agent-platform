import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { memoryApi } from '../../api/memory'
import { toolsApi } from '../../api/tools'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { toFriendlyError } from '../../utils/errors'
import type { AgentMemoryResponse } from '../../types/memory'
import styles from './AgentMemoryTab.module.css'

const MEMORY_TOOL_NAMES = ['save_memory', 'forget_memory']

/**
 * Long-term memory has no dedicated on/off setting of its own -- it IS the {@code save_memory}/
 * {@code forget_memory} tools' own enablement (see the Tools tab), reusing that existing
 * mechanism rather than adding a second, parallel toggle. This tab reads that same state purely
 * for display.
 */
export function AgentMemoryTab({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { data: memories, isLoading, error, reload } = useAsync(() => memoryApi.list(organizationId, agentId), [organizationId, agentId])
  const { data: tools } = useAsync(() => toolsApi.listAvailable(organizationId, agentId), [organizationId, agentId])
  const [deleteError, setDeleteError] = useState<string | null>(null)

  const memoryEnabled = tools?.some((tool) => MEMORY_TOOL_NAMES.includes(tool.toolName) && tool.enabled) ?? false

  async function handleDelete(memoryId: string) {
    setDeleteError(null)
    try {
      await memoryApi.delete(organizationId, agentId, memoryId)
      reload()
    } catch (err) {
      setDeleteError(toFriendlyError(err).message)
    }
  }

  return (
    <Card title="Memory">
      <div className={styles.stack}>
        <div className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Status</span>
          <Badge tone={memoryEnabled ? 'success' : 'neutral'}>{memoryEnabled ? 'Enabled' : 'Disabled'}</Badge>
        </div>
        {!memoryEnabled && (
          <p className={styles.hint}>
            Enable the "Save Memory" and "Forget Memory" tools in the Tools tab to let this agent remember durable
            facts (like budget or preferences) across conversations.
          </p>
        )}

        {deleteError && <p className={styles.error}>{deleteError}</p>}

        <AsyncBoundary data={memories} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading memory...">
          {(currentMemories) => <MemoryList memories={currentMemories} onDelete={handleDelete} />}
        </AsyncBoundary>
      </div>
    </Card>
  )
}

function MemoryList({ memories, onDelete }: { memories: AgentMemoryResponse[]; onDelete: (memoryId: string) => void }) {
  if (memories.length === 0) {
    return <EmptyState title="No memory yet" description="Facts the agent learns from customers will appear here." />
  }

  return (
    <div className={styles.list}>
      {memories.map((memory) => (
        <div key={memory.id} className={styles.item}>
          <div className={styles.itemFact}>
            <span className={styles.itemKey}>{memory.key.replace(/_/g, ' ')}</span>: {memory.value}
            <div className={styles.itemMeta}>{memory.memoryType}</div>
          </div>
          <Button variant="ghost" onClick={() => onDelete(memory.id)}>
            Delete
          </Button>
        </div>
      ))}
    </div>
  )
}
