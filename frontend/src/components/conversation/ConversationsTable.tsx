import { useNavigate } from 'react-router-dom'
import { Badge } from '../ui/Badge'
import { formatDateTime } from '../../utils/formatters'
import type { ConversationSummaryResponse } from '../../types/conversation'
import styles from './ConversationsTable.module.css'

interface ConversationsTableProps {
  organizationId: string
  conversations: ConversationSummaryResponse[]
  showAgentColumn?: boolean
}

export function ConversationsTable({ organizationId, conversations, showAgentColumn = false }: ConversationsTableProps) {
  const navigate = useNavigate()

  return (
    <div className={styles.tableScroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            <th>Conversation ID</th>
            {showAgentColumn && <th>Agent</th>}
            <th>Status</th>
            <th>Created</th>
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
              <td className={styles.idCell}>{conversation.id}</td>
              {showAgentColumn && <td className={styles.idCell}>{conversation.agentId}</td>}
              <td>
                <Badge>{conversation.status}</Badge>
              </td>
              <td>{formatDateTime(conversation.createdAt)}</td>
              <td>{formatDateTime(conversation.updatedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
