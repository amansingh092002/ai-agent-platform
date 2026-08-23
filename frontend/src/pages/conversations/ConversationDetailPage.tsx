import { useNavigate, useParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { conversationsApi } from '../../api/conversations'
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
  const { data, isLoading, error, reload } = useAsync(
    () => conversationsApi.get(organizationId!, conversationId!),
    [organizationId, conversationId],
  )

  return (
    <div>
      <PageHeader
        title="Conversation"
        description={conversationId}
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
                  <span className={styles.metaLabel}>Agent</span>
                  <p className={styles.metaValue}>{conversation.agentId}</p>
                </div>
                <div>
                  <span className={styles.metaLabel}>Status</span>
                  <p className={styles.metaValue}>
                    <Badge>{conversation.status}</Badge>
                  </p>
                </div>
                <div>
                  <span className={styles.metaLabel}>Created</span>
                  <p className={styles.metaValue}>{formatDateTime(conversation.createdAt)}</p>
                </div>
                <div>
                  <span className={styles.metaLabel}>Updated</span>
                  <p className={styles.metaValue}>{formatDateTime(conversation.updatedAt)}</p>
                </div>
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
