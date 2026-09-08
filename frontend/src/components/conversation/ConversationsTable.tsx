import { useNavigate } from 'react-router-dom'
import { Badge } from '../ui/Badge'
import { StatusIndicator } from '../ui/StatusIndicator'
import { CustomerIcon } from '../ui/icons'
import { formatDateTime } from '../../utils/formatters'
import type { ConversationStatus, ConversationSummaryResponse } from '../../types/conversation'
import styles from './ConversationsTable.module.css'

interface ConversationsTableProps {
  organizationId: string
  conversations: ConversationSummaryResponse[]
  showAgentColumn?: boolean
  /** Client mode swaps the raw conversation id / agent id columns for a Channel badge and a
   * "View customer" link (or "Website visitor" when the conversation has no linked Customer 360
   * record) -- business-readable, no raw implementation ids. Admin mode is unchanged. */
  mode?: 'client' | 'admin'
  /** Client mode's Agent column shows a name, never a raw id -- callers already have this list
   * loaded for their own agent filter, so it's passed in rather than re-fetched here. */
  agentNameById?: Record<string, string>
}

const STATUS_TONE: Record<ConversationStatus, 'success' | 'neutral'> = {
  ACTIVE: 'success',
  CLOSED: 'neutral',
}

export function ConversationsTable({
  organizationId,
  conversations,
  showAgentColumn = false,
  mode = 'admin',
  agentNameById,
}: ConversationsTableProps) {
  const navigate = useNavigate()
  const isClient = mode === 'client'

  return (
    <div className={styles.tableScroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            {isClient ? (
              <>
                <th>Channel</th>
                <th>Customer</th>
              </>
            ) : (
              <th>Conversation ID</th>
            )}
            {showAgentColumn && <th>Agent</th>}
            <th>Status</th>
            {!isClient && <th>Created</th>}
            <th>Updated</th>
          </tr>
        </thead>
        <tbody>
          {conversations.map((conversation) => (
            <tr
              key={conversation.id}
              className={styles.row}
              onClick={() => navigate(`/organizations/${organizationId}/conversations/${conversation.id}`)}
            >
              {isClient ? (
                <>
                  <td>
                    <Badge tone="neutral">{conversation.channel.replaceAll('_', ' ')}</Badge>
                  </td>
                  <td>
                    {conversation.customerId ? (
                      <a
                        href={`/organizations/${organizationId}/customers/${conversation.customerId}`}
                        className={styles.customerLink}
                        onClick={(e) => {
                          e.stopPropagation()
                          navigate(`/organizations/${organizationId}/customers/${conversation.customerId}`)
                        }}
                      >
                        <CustomerIcon width={14} height={14} aria-hidden="true" />
                        View customer
                      </a>
                    ) : (
                      <span className={styles.idCell}>Website visitor</span>
                    )}
                  </td>
                </>
              ) : (
                <td className={styles.idCell}>{conversation.id}</td>
              )}
              {showAgentColumn && (
                <td className={isClient ? undefined : styles.idCell}>
                  {isClient ? (agentNameById?.[conversation.agentId] ?? 'AI Employee') : conversation.agentId}
                </td>
              )}
              <td>
                <StatusIndicator tone={STATUS_TONE[conversation.status] ?? 'neutral'}>{conversation.status}</StatusIndicator>
              </td>
              {!isClient && <td>{formatDateTime(conversation.createdAt)}</td>}
              <td>{formatDateTime(conversation.updatedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
