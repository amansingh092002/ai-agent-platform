import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { instagramApi } from '../../api/instagram'
import { agentsApi } from '../../api/agents'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { Select } from '../../components/ui/Input'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { InstagramConnectionResponse } from '../../types/instagram'
import styles from './SettingsTabs.module.css'

const STATUS_TONE: Record<InstagramConnectionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_CONNECTED: 'neutral',
  CONNECTED: 'success',
  ERROR: 'danger',
  DISCONNECTED: 'neutral',
}

const STATUS_LABEL: Record<InstagramConnectionResponse['status'], string> = {
  NOT_CONNECTED: 'Not connected',
  CONNECTED: 'Connected',
  ERROR: 'Needs attention',
  DISCONNECTED: 'Disconnected',
}

/**
 * Mirrors CrmIntegrationTab's classic-redirect flow (Connect returns a Meta authorization URL the
 * whole browser navigates to, Meta redirects back to a public backend callback which redirects
 * back here with ?instagram=connected|error) combined with WhatsAppIntegrationTab's default-agent
 * selector -- see {@code InstagramOAuthService}'s backend Javadoc for why Instagram uses this
 * flow rather than WhatsApp's Embedded Signup popup.
 */
export function InstagramIntegrationTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: connection, isLoading, error, reload } = useAsync(() => instagramApi.getStatus(organizationId), [organizationId])
  const [searchParams, setSearchParams] = useSearchParams()
  const redirectResult = searchParams.get('instagram')

  function dismissRedirectBanner() {
    const next = new URLSearchParams(searchParams)
    next.delete('instagram')
    setSearchParams(next, { replace: true })
  }

  return (
    <Card title="Instagram">
      {redirectResult && (
        <div className={redirectResult === 'connected' ? styles.success : styles.error} style={{ marginBottom: 'var(--space-4)' }}>
          {redirectResult === 'connected' ? 'Instagram connected.' : 'Connecting Instagram failed. Please try again.'}
          <Button variant="ghost" onClick={dismissRedirectBanner} style={{ marginLeft: 'var(--space-3)' }}>
            Dismiss
          </Button>
        </div>
      )}
      <AsyncBoundary data={connection} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading Instagram channel...">
        {(currentConnection) => (
          <InstagramIntegrationContent
            organizationId={organizationId}
            connection={currentConnection}
            canManage={canManage}
            onChanged={reload}
          />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function InstagramIntegrationContent({
  organizationId,
  connection,
  canManage,
  onChanged,
}: {
  organizationId: string
  connection: InstagramConnectionResponse
  canManage: boolean
  onChanged: () => void
}) {
  const [isConnecting, setIsConnecting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const { data: agents } = useAsync(() => agentsApi.list(organizationId, 'ACTIVE'), [organizationId])

  async function handleConnect() {
    setActionError(null)
    setIsConnecting(true)
    try {
      const { authorizationUrl } = await instagramApi.connect(organizationId)
      // Navigates the whole browser to Meta's consent screen -- Meta will redirect back to a
      // public backend callback endpoint (never this SPA route directly) once the customer
      // approves, which itself redirects back here with ?instagram=connected|error.
      window.location.href = authorizationUrl
    } catch (err) {
      setActionError(toFriendlyError(err).message)
      setIsConnecting(false)
    }
  }

  async function handleDisconnect() {
    setActionError(null)
    try {
      await instagramApi.disconnect(organizationId)
      onChanged()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    }
  }

  async function handleDefaultAgentChange(agentId: string) {
    if (!agentId) {
      return
    }
    setActionError(null)
    try {
      await instagramApi.setDefaultAgent(organizationId, { agentId })
      onChanged()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    }
  }

  if (!canManage) {
    return (
      <div className={styles.stack}>
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Status</span>
          <Badge tone={STATUS_TONE[connection.status]}>{STATUS_LABEL[connection.status]}</Badge>
        </p>
        <p className={styles.hint}>Only owners and admins can manage the Instagram connection.</p>
      </div>
    )
  }

  const isConnected = connection.status === 'CONNECTED' || connection.status === 'ERROR'

  return (
    <div className={styles.stack}>
      {actionError && <p className={styles.error}>{actionError}</p>}

      <div className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Status</span>
        <Badge tone={STATUS_TONE[connection.status]}>{STATUS_LABEL[connection.status]}</Badge>
      </div>

      {connection.status === 'ERROR' && (
        <p className={styles.hint}>Your Instagram connection needs attention -- reconnect below to restore this channel.</p>
      )}

      {isConnected && connection.username && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Username</span>
          <span>@{connection.username}</span>
        </p>
      )}

      {isConnected && agents && (
        <div className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Agent</span>
          <Select value={connection.defaultAgentId ?? ''} onChange={(e) => handleDefaultAgentChange(e.target.value)}>
            <option value="" disabled>
              Select an agent...
            </option>
            {agents.map((agent) => (
              <option key={agent.id} value={agent.id}>
                {agent.name}
              </option>
            ))}
          </Select>
        </div>
      )}

      {!isConnected ? (
        <div className={styles.formActions}>
          <Button onClick={handleConnect} isLoading={isConnecting}>
            Connect Instagram
          </Button>
        </div>
      ) : (
        <div className={styles.formActions}>
          <Button variant="secondary" onClick={handleConnect} isLoading={isConnecting}>
            Reconnect
          </Button>
          <Button variant="danger" onClick={handleDisconnect}>
            Disconnect
          </Button>
        </div>
      )}

      <p className={styles.hint}>
        Once connected, incoming Instagram DMs to this account are handled by the selected agent -- with the same knowledge
        base, tools, memory, and human-approval behavior as every other channel. Disconnecting stops new messages from being
        processed but never deletes existing conversation history.
      </p>
    </div>
  )
}
