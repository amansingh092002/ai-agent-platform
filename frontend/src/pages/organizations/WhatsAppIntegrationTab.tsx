import { useEffect, useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { whatsappApi } from '../../api/whatsapp'
import { agentsApi } from '../../api/agents'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { Select } from '../../components/ui/Input'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { WhatsAppConnectionResponse } from '../../types/whatsapp'
import styles from './SettingsTabs.module.css'

const STATUS_TONE: Record<WhatsAppConnectionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_CONNECTED: 'neutral',
  CONNECTED: 'success',
  ERROR: 'danger',
  DISCONNECTED: 'neutral',
}

const STATUS_LABEL: Record<WhatsAppConnectionResponse['status'], string> = {
  NOT_CONNECTED: 'Not connected',
  CONNECTED: 'Connected',
  ERROR: 'Needs attention',
  DISCONNECTED: 'Disconnected',
}

// Platform-owner values (one-time Meta developer app setup, never a per-customer secret) --
// see .env.example. The Connect button degrades to a clear explanatory message, never a broken
// action, when these are unset (the expected state for local development).
const META_APP_ID = import.meta.env.VITE_META_APP_ID as string | undefined
const META_CONFIG_ID = import.meta.env.VITE_META_CONFIG_ID as string | undefined
const FACEBOOK_SDK_SRC = 'https://connect.facebook.net/en_US/sdk.js'

declare global {
  interface Window {
    FB?: {
      init: (options: { appId: string; version: string; xfbml: boolean }) => void
      login: (
        callback: (response: { authResponse?: { code?: string } }) => void,
        options: { config_id: string; response_type: string; override_default_response_type: boolean },
      ) => void
    }
    fbAsyncInit?: () => void
  }
}

/** Loads Meta's JS SDK exactly once per page, regardless of how many times this component mounts. */
function useFacebookSdk(): boolean {
  const [isReady, setIsReady] = useState(Boolean(window.FB))

  useEffect(() => {
    if (!META_APP_ID || window.FB) {
      return
    }
    window.fbAsyncInit = () => {
      window.FB?.init({ appId: META_APP_ID, version: 'v20.0', xfbml: false })
      setIsReady(true)
    }
    if (!document.querySelector(`script[src="${FACEBOOK_SDK_SRC}"]`)) {
      const script = document.createElement('script')
      script.src = FACEBOOK_SDK_SRC
      script.async = true
      script.defer = true
      document.body.appendChild(script)
    }
  }, [])

  return isReady
}

/**
 * Mirrors CrmIntegrationTab/CalendarIntegrationTab's structure -- the one difference is the
 * connect flow itself: WhatsApp Embedded Signup is a Meta JS SDK popup, not a browser redirect,
 * so "Connect" calls `FB.login` directly rather than navigating away (see {@code
 * WhatsAppOnboardingService}'s backend Javadoc for why there is no public OAuth callback here at
 * all). The platform owner's one-time Meta app setup (VITE_META_APP_ID/VITE_META_CONFIG_ID) is
 * required for this button to actually do anything -- see the README's WhatsApp section.
 */
export function WhatsAppIntegrationTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: connection, isLoading, error, reload } = useAsync(() => whatsappApi.getStatus(organizationId), [organizationId])

  return (
    <Card title="WhatsApp">
      <AsyncBoundary data={connection} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading WhatsApp channel...">
        {(currentConnection) => (
          <WhatsAppIntegrationContent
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

function WhatsAppIntegrationContent({
  organizationId,
  connection,
  canManage,
  onChanged,
}: {
  organizationId: string
  connection: WhatsAppConnectionResponse
  canManage: boolean
  onChanged: () => void
}) {
  const isSdkReady = useFacebookSdk()
  const [isConnecting, setIsConnecting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const { data: agents } = useAsync(() => agentsApi.list(organizationId, 'ACTIVE'), [organizationId])

  function handleConnect() {
    if (!META_APP_ID || !META_CONFIG_ID) {
      setActionError('WhatsApp is not configured for this deployment yet -- ask your platform administrator to set up Meta Embedded Signup.')
      return
    }
    if (!isSdkReady || !window.FB) {
      setActionError('WhatsApp connection is still loading -- please try again in a moment.')
      return
    }
    setActionError(null)
    setIsConnecting(true)

    let phoneNumberId: string | null = null
    let businessAccountId: string | null = null
    const onSignupMessage = (event: MessageEvent) => {
      if (event.origin !== 'https://www.facebook.com' || typeof event.data !== 'object') {
        return
      }
      const payload = event.data as { type?: string; event?: string; data?: { phone_number_id?: string; waba_id?: string } }
      if (payload.type === 'WA_EMBEDDED_SIGNUP' && payload.event === 'FINISH' && payload.data) {
        phoneNumberId = payload.data.phone_number_id ?? null
        businessAccountId = payload.data.waba_id ?? null
      }
    }
    window.addEventListener('message', onSignupMessage);

    window.FB.login(
      async (response) => {
        window.removeEventListener('message', onSignupMessage)
        const code = response.authResponse?.code
        if (!code || !phoneNumberId) {
          setActionError('WhatsApp connection was not completed.')
          setIsConnecting(false)
          return
        }
        try {
          await whatsappApi.connect(organizationId, { code, phoneNumberId, businessAccountId })
          onChanged()
        } catch (err) {
          setActionError(toFriendlyError(err).message)
        } finally {
          setIsConnecting(false)
        }
      },
      { config_id: META_CONFIG_ID, response_type: 'code', override_default_response_type: true },
    )
  }

  async function handleDisconnect() {
    setActionError(null)
    try {
      await whatsappApi.disconnect(organizationId)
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
      await whatsappApi.setDefaultAgent(organizationId, { agentId })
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
        <p className={styles.hint}>Only owners and admins can manage the WhatsApp connection.</p>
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
        <p className={styles.hint}>Your WhatsApp connection needs attention -- reconnect below to restore this channel.</p>
      )}

      {isConnected && connection.displayPhoneNumber && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Number</span>
          <span>{connection.displayPhoneNumber}</span>
        </p>
      )}

      {isConnected && connection.externalBusinessName && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Business</span>
          <span>{connection.externalBusinessName}</span>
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
            Connect WhatsApp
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

      {!META_APP_ID || !META_CONFIG_ID ? (
        <p className={styles.hint}>
          WhatsApp requires a one-time Meta developer app setup by your platform administrator before it can be connected here.
        </p>
      ) : (
        <p className={styles.hint}>
          Once connected, incoming WhatsApp messages to this number are handled by the selected agent -- with the same knowledge
          base, tools, memory, and human-approval behavior as every other channel. Disconnecting stops new messages from being
          processed but never deletes existing conversation history.
        </p>
      )}
    </div>
  )
}
