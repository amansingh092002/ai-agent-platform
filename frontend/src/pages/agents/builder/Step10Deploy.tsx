import { useState } from 'react'
import { Link } from 'react-router-dom'
import { whatsappApi } from '../../../api/whatsapp'
import { instagramApi } from '../../../api/instagram'
import { voiceApi } from '../../../api/voice'
import { Card } from '../../../components/ui/Card'
import { Button } from '../../../components/ui/Button'
import { Alert } from '../../../components/ui/Alert'
import { CheckCircleIcon } from '../../../components/ui/icons'
import { toFriendlyError } from '../../../utils/errors'
import type { BuilderState, ChannelKey } from './builderState'
import styles from './Step10Deploy.module.css'

interface Props {
  organizationId: string
  state: BuilderState
  onBack: () => void
  onFinish: () => void
}

/**
 * "Deploy" performs the channel wiring the Channels step deliberately deferred (see
 * `Step6Channels`) -- calling the exact same `setDefaultAgent` endpoints `ClientChannelsTab`
 * already uses, never a new deployment mechanism. The agent itself has been real (and testable)
 * since the Identity step; this is the moment it becomes reachable by real customers on the
 * channels the user explicitly chose.
 */
export function Step10Deploy({ organizationId, state, onBack, onFinish }: Props) {
  const [isDeploying, setIsDeploying] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [deployed, setDeployed] = useState(false)

  async function handleDeploy() {
    if (!state.agent) {
      return
    }
    setError(null)
    setIsDeploying(true)
    try {
      await Promise.all(state.selectedChannels.map((channel) => wireChannel(channel, organizationId, state.agent!.id)))
      setDeployed(true)
    } catch (err) {
      setError(toFriendlyError(err).message)
    } finally {
      setIsDeploying(false)
    }
  }

  if (deployed) {
    return (
      <Card>
        <div className={styles.successStack}>
          <span className={styles.successIcon} aria-hidden="true">
            <CheckCircleIcon width={28} height={28} />
          </span>
          <h2 className={styles.successTitle}>Your AI Employee is live</h2>
          <p className={styles.successDescription}>
            {state.agent!.name} is ready to go{state.selectedChannels.length > 0 ? ` on ${state.selectedChannels.join(', ')}` : ''}.
          </p>
          <div className={styles.nextActions}>
            <Link to={`/organizations/${organizationId}/agents/${state.agent!.id}`}>
              <Button variant="secondary">Test Employee</Button>
            </Link>
            <Link to={`/organizations/${organizationId}/conversations`}>
              <Button variant="secondary">View Conversations</Button>
            </Link>
            <Link to={`/organizations/${organizationId}/customers`}>
              <Button variant="secondary">View Customers</Button>
            </Link>
            <Link to={`/organizations/${organizationId}/journeys`}>
              <Button variant="secondary">Configure Journey</Button>
            </Link>
            <Link to={`/organizations/${organizationId}/analytics`}>
              <Button variant="secondary">View Analytics</Button>
            </Link>
          </div>
          <Button variant="ghost" onClick={onFinish}>
            Back to AI Employees
          </Button>
        </div>
      </Card>
    )
  }

  return (
    <Card>
      <div className={styles.stack}>
        <div>
          <h2 className={styles.title}>Deploy {state.agent?.name}</h2>
          <p className={styles.description}>
            {state.selectedChannels.length > 0
              ? `This will connect ${state.agent?.name} to ${state.selectedChannels.join(', ')}. New conversations on ${
                  state.selectedChannels.length === 1 ? 'that channel' : 'those channels'
                } will be routed here.`
              : "No channels were selected, so this AI Employee won't be connected to any real channel yet -- you can always deploy it to a channel later from Settings → Channels."}
          </p>
        </div>

        {error && <Alert tone="danger">{error}</Alert>}

        <div className={styles.actions}>
          <Button type="button" variant="secondary" onClick={onBack}>
            Back
          </Button>
          <Button type="button" onClick={handleDeploy} isLoading={isDeploying}>
            Deploy AI Employee
          </Button>
        </div>
      </div>
    </Card>
  )
}

function wireChannel(channel: ChannelKey, organizationId: string, agentId: string): Promise<void> {
  switch (channel) {
    case 'WHATSAPP':
      return whatsappApi.setDefaultAgent(organizationId, { agentId })
    case 'INSTAGRAM':
      return instagramApi.setDefaultAgent(organizationId, { agentId })
    case 'VOICE':
      return voiceApi.setDefaultAgent(organizationId, { agentId })
  }
}
