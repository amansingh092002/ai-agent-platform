import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { crmApi } from '../../api/crm'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { CrmConnectionResponse } from '../../types/crm'
import styles from './SettingsTabs.module.css'

const STATUS_TONE: Record<CrmConnectionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_CONNECTED: 'neutral',
  CONNECTED: 'success',
  ERROR: 'danger',
  DISCONNECTED: 'neutral',
}

const STATUS_LABEL: Record<CrmConnectionResponse['status'], string> = {
  NOT_CONNECTED: 'Not connected',
  CONNECTED: 'Connected',
  ERROR: 'Needs attention',
  DISCONNECTED: 'Disconnected',
}

/** Mirrors CalendarIntegrationTab's structure exactly -- see that component for the established pattern. HubSpot is currently the only supported CRM provider (see CrmProviderType). */
export function CrmIntegrationTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: connection, isLoading, error, reload } = useAsync(() => crmApi.getStatus(organizationId), [organizationId])
  const [searchParams, setSearchParams] = useSearchParams()
  const redirectResult = searchParams.get('crm')

  function dismissRedirectBanner() {
    const next = new URLSearchParams(searchParams)
    next.delete('crm')
    setSearchParams(next, { replace: true })
  }

  return (
    <Card title="CRM (HubSpot)">
      {redirectResult && (
        <div className={redirectResult === 'connected' ? styles.success : styles.error} style={{ marginBottom: 'var(--space-4)' }}>
          {redirectResult === 'connected' ? 'HubSpot connected.' : 'Connecting HubSpot failed. Please try again.'}
          <Button variant="ghost" onClick={dismissRedirectBanner} style={{ marginLeft: 'var(--space-3)' }}>
            Dismiss
          </Button>
        </div>
      )}
      <AsyncBoundary data={connection} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading CRM integration...">
        {(currentConnection) => (
          <CrmIntegrationContent organizationId={organizationId} connection={currentConnection} canManage={canManage} onChanged={reload} />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function CrmIntegrationContent({
  organizationId,
  connection,
  canManage,
  onChanged,
}: {
  organizationId: string
  connection: CrmConnectionResponse
  canManage: boolean
  onChanged: () => void
}) {
  const [isConnecting, setIsConnecting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  async function handleConnect() {
    setActionError(null)
    setIsConnecting(true)
    try {
      const { authorizationUrl } = await crmApi.connect(organizationId)
      // Navigates the whole browser to HubSpot's consent screen -- HubSpot will redirect back to a
      // public backend callback endpoint (never this SPA route directly) once the customer
      // approves, which itself redirects back here with ?crm=connected|error.
      window.location.href = authorizationUrl
    } catch (err) {
      setActionError(toFriendlyError(err).message)
      setIsConnecting(false)
    }
  }

  async function handleDisconnect() {
    setActionError(null)
    try {
      await crmApi.disconnect(organizationId)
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
        <p className={styles.hint}>Only owners and admins can manage the HubSpot connection.</p>
      </div>
    )
  }

  return (
    <div className={styles.stack}>
      {actionError && <p className={styles.error}>{actionError}</p>}

      <div className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Status</span>
        <Badge tone={STATUS_TONE[connection.status]}>{STATUS_LABEL[connection.status]}</Badge>
      </div>

      {connection.status === 'ERROR' && (
        <p className={styles.hint}>Your HubSpot connection needs attention -- reconnect below to restore lead synchronization.</p>
      )}

      {(connection.status === 'CONNECTED' || connection.status === 'ERROR') && connection.externalAccountId && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Account</span>
          <span>{connection.externalAccountId}</span>
        </p>
      )}

      {connection.status === 'NOT_CONNECTED' || connection.status === 'DISCONNECTED' ? (
        <div className={styles.formActions}>
          <Button onClick={handleConnect} isLoading={isConnecting}>
            Connect HubSpot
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
        When connected, captured leads are automatically synchronized to HubSpot. Disconnecting never deletes or blocks local lead
        capture -- leads keep being captured and stored on this platform regardless of CRM connection status.
      </p>
    </div>
  )
}
