import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { conversationsApi } from '../../api/conversations'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { Card } from '../../components/ui/Card'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { formatDateTime } from '../../utils/formatters'
import styles from './ConversationDetailPage.module.css'

export function ConversationDetailPage() {
  const { organizationId, conversationId } = useParams<{ organizationId: string; conversationId: string }>()
  const navigate = useNavigate()
  const { mode } = useUiMode()
  const isClient = mode === 'client'
  const { data, isLoading, error, reload } = useAsync(
    () => conversationsApi.get(organizationId!, conversationId!),
    [organizationId, conversationId],
  )
  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])

  return (
    <div>
      <PageHeader
        title="Conversation"
        description={isClient ? undefined : conversationId}
        actions={
          <Button variant="secondary" onClick={() => navigate(`/organizations/${organizationId}/conversations`)}>
            Back to conversations
          </Button>
        }
      />

      <AsyncBoundary data={data} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading conversation...">
        {(conversation) => (
          <div className={styles.stack}>
            <Card title="Details">
              <div className={styles.metaGrid}>
                <div>
                  <span className={styles.metaLabel}>{isClient ? 'AI Employee' : 'Agent'}</span>
                  <p className={styles.metaValue}>
                    {isClient
                      ? (agents?.find((agent) => agent.id === conversation.agentId)?.name ?? 'AI Employee')
                      : conversation.agentId}
                  </p>
                </div>
                {isClient && (
                  <div>
                    <span className={styles.metaLabel}>Channel</span>
                    <p className={styles.metaValue}>
                      <Badge tone="neutral">{conversation.channel.replaceAll('_', ' ')}</Badge>
                    </p>
                  </div>
                )}
                <div>
                  <span className={styles.metaLabel}>Status</span>
                  <p className={styles.metaValue}>
                    <Badge>{conversation.status}</Badge>
                  </p>
                </div>
                {!isClient && (
                  <div>
                    <span className={styles.metaLabel}>Created</span>
                    <p className={styles.metaValue}>{formatDateTime(conversation.createdAt)}</p>
                  </div>
                )}
                <div>
                  <span className={styles.metaLabel}>Updated</span>
                  <p className={styles.metaValue}>{formatDateTime(conversation.updatedAt)}</p>
                </div>
                {isClient && conversation.customerId && (
                  <div>
                    <span className={styles.metaLabel}>Customer</span>
                    <p className={styles.metaValue}>
                      <a href={`/organizations/${organizationId}/customers/${conversation.customerId}`}>View customer</a>
                    </p>
                  </div>
                )}
              </div>
            </Card>

            <Card title="Messages">
              {conversation.messages.length === 0 ? (
                <p className={styles.empty}>No messages in this conversation.</p>
              ) : (
                <div className={styles.messages}>
                  {conversation.messages.map((message) => (
                    <div key={message.id} className={styles.messageRow} data-role={message.role}>
                      <div className={styles.bubble}>
                        <p className={styles.bubbleText}>{message.content}</p>
                        <span className={styles.bubbleMeta}>
                          {message.role} &middot; {formatDateTime(message.createdAt)}
                        </span>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </Card>
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}
