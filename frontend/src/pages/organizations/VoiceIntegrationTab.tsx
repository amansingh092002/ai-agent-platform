import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { voiceApi } from '../../api/voice'
import { agentsApi } from '../../api/agents'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { Input, Select } from '../../components/ui/Input'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { AfterHoursBehavior, AgentVoiceConfigResponse, VoiceConnectionResponse } from '../../types/voice'
import styles from './SettingsTabs.module.css'

const STATUS_TONE: Record<VoiceConnectionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_CONNECTED: 'neutral',
  CONNECTED: 'success',
  ERROR: 'danger',
  DISCONNECTED: 'neutral',
}

const STATUS_LABEL: Record<VoiceConnectionResponse['status'], string> = {
  NOT_CONNECTED: 'Not connected',
  CONNECTED: 'Connected',
  ERROR: 'Needs attention',
  DISCONNECTED: 'Disconnected',
}

/** Standard (turn-based Gather/Say) / Real-time Audio (streaming, no live LLM streaming) / Full Real-time Agent (streaming audio + streaming LLM generation) -- see RealtimeVoiceAvailability's Javadoc for the exact backend checks this mirrors. */
function callExperience(connection: VoiceConnectionResponse): { label: string; tone: 'neutral' | 'success' } {
  if (connection.llmStreamingAvailable) {
    return { label: 'Full Real-time Agent', tone: 'success' }
  }
  if (connection.realtimeVoiceAvailable) {
    return { label: 'Real-time Audio', tone: 'success' }
  }
  return { label: 'Standard', tone: 'neutral' }
}

const AFTER_HOURS_LABEL: Record<AfterHoursBehavior, string> = {
  VOICEMAIL_MESSAGE: 'Play a voicemail-style message',
  TRANSFER: 'Transfer to the human number',
  END_CALL: 'End the call',
}

/**
 * Mirrors WhatsAppIntegrationTab's structure -- the one meaningful difference is the connect flow
 * itself: there is no OAuth/embedded-signup popup here (see OrganizationVoiceConnection's backend
 * Javadoc for why), so "Connect" is a plain phone-number field the server independently verifies
 * against the platform's own Twilio account before ever persisting it.
 */
export function VoiceIntegrationTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: connection, isLoading, error, reload } = useAsync(() => voiceApi.getStatus(organizationId), [organizationId])

  return (
    <Card title="Voice">
      <AsyncBoundary data={connection} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading Voice channel...">
        {(currentConnection) => (
          <VoiceIntegrationContent organizationId={organizationId} connection={currentConnection} canManage={canManage} onChanged={reload} />
        )}
      </AsyncBoundary>
    </Card>
  )
}

function VoiceIntegrationContent({
  organizationId,
  connection,
  canManage,
  onChanged,
}: {
  organizationId: string
  connection: VoiceConnectionResponse
  canManage: boolean
  onChanged: () => void
}) {
  const [phoneNumberInput, setPhoneNumberInput] = useState('')
  const [transferNumberInput, setTransferNumberInput] = useState(connection.transferPhoneNumber ?? '')
  const [isConnecting, setIsConnecting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const { data: agents } = useAsync(() => agentsApi.list(organizationId, 'ACTIVE'), [organizationId])

  async function handleConnect() {
    if (!phoneNumberInput.trim()) {
      setActionError('Enter a phone number from your platform Twilio account.')
      return
    }
    setActionError(null)
    setIsConnecting(true)
    try {
      await voiceApi.connect(organizationId, { phoneNumber: phoneNumberInput.trim() })
      setPhoneNumberInput('')
      onChanged()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    } finally {
      setIsConnecting(false)
    }
  }

  async function handleDisconnect() {
    setActionError(null)
    try {
      await voiceApi.disconnect(organizationId)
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
      await voiceApi.setDefaultAgent(organizationId, { agentId })
      onChanged()
    } catch (err) {
      setActionError(toFriendlyError(err).message)
    }
  }

  async function handleSaveTransferNumber() {
    setActionError(null)
    try {
      await voiceApi.setTransferNumber(organizationId, { transferPhoneNumber: transferNumberInput.trim() || null })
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
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Call experience</span>
          <Badge tone={callExperience(connection).tone}>{callExperience(connection).label}</Badge>
        </p>
        <p className={styles.hint}>Only owners and admins can manage the Voice connection.</p>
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

      <div className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Call experience</span>
        <Badge tone={callExperience(connection).tone}>{callExperience(connection).label}</Badge>
      </div>
      <p className={styles.hint}>
        {connection.llmStreamingAvailable
          ? 'Calls use low-latency streaming audio and streaming AI responses, with natural interruption support.'
          : connection.realtimeVoiceAvailable
            ? 'Calls use low-latency streaming audio with natural interruption support.'
            : 'Real-time streaming is not configured on this deployment -- calls use the standard turn-based voice flow.'}
      </p>

      {connection.status === 'ERROR' && (
        <p className={styles.hint}>Your Voice connection needs attention -- reconnect below to restore this channel.</p>
      )}

      {isConnected && connection.phoneNumber && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Number</span>
          <span>{connection.phoneNumber}</span>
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

      {isConnected && (
        <div className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Transfer to</span>
          <Input
            placeholder="+15550001111 (optional)"
            value={transferNumberInput}
            onChange={(e) => setTransferNumberInput(e.target.value)}
          />
          <Button variant="secondary" onClick={handleSaveTransferNumber}>
            Save
          </Button>
        </div>
      )}

      {!isConnected ? (
        <div className={styles.formActions} style={{ gap: 'var(--space-3)' }}>
          <Input
            placeholder="+15550001111"
            aria-label="Phone number"
            value={phoneNumberInput}
            onChange={(e) => setPhoneNumberInput(e.target.value)}
          />
          <Button onClick={handleConnect} isLoading={isConnecting}>
            Connect Voice
          </Button>
        </div>
      ) : (
        <div className={styles.formActions}>
          <Button variant="danger" onClick={handleDisconnect}>
            Disconnect
          </Button>
        </div>
      )}

      <p className={styles.hint}>
        A Voice number must already belong to this platform&apos;s own Twilio account -- ask your platform administrator for one to
        connect. Once connected, incoming and outbound calls to this number are handled by the selected agent, with the same
        knowledge base, tools, memory, and human-approval behavior as every other channel.
      </p>

      {isConnected && connection.defaultAgentId && (
        <AgentVoiceConfigEditor organizationId={organizationId} agentId={connection.defaultAgentId} />
      )}
    </div>
  )
}

function AgentVoiceConfigEditor({ organizationId, agentId }: { organizationId: string; agentId: string }) {
  const { data: config, isLoading, error, reload } = useAsync(() => voiceApi.getAgentConfig(organizationId, agentId), [organizationId, agentId])

  return (
    <div className={styles.stack}>
      <h3 className={styles.readonlyLabel} style={{ width: 'auto' }}>
        Voice settings for this agent
      </h3>
      <AsyncBoundary data={config} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading voice settings...">
        {(currentConfig) => <AgentVoiceConfigForm organizationId={organizationId} agentId={agentId} config={currentConfig} onSaved={reload} />}
      </AsyncBoundary>
    </div>
  )
}

function AgentVoiceConfigForm({
  organizationId,
  agentId,
  config,
  onSaved,
}: {
  organizationId: string
  agentId: string
  config: AgentVoiceConfigResponse
  onSaved: () => void
}) {
  const [form, setForm] = useState(config)
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)

  async function handleSave() {
    setSaveError(null)
    setSaved(false)
    setIsSaving(true)
    try {
      await voiceApi.updateAgentConfig(organizationId, agentId, {
        voiceEnabled: form.voiceEnabled,
        voiceId: form.voiceId,
        language: form.language,
        speakingRate: form.speakingRate,
        greeting: form.greeting,
        interruptionEnabled: form.interruptionEnabled,
        maxCallDurationSeconds: form.maxCallDurationSeconds,
        fallbackMessage: form.fallbackMessage,
        businessHoursStart: form.businessHoursStart,
        businessHoursEnd: form.businessHoursEnd,
        businessHoursTimezone: form.businessHoursTimezone,
        afterHoursBehavior: form.afterHoursBehavior,
        transcriptStorageEnabled: form.transcriptStorageEnabled,
      })
      setSaved(true)
      onSaved()
    } catch (err) {
      setSaveError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <div className={styles.form}>
      {saveError && <p className={styles.error}>{saveError}</p>}
      {saved && <p className={styles.success}>Voice settings saved.</p>}

      <label className={styles.readonlyRow}>
        <input
          type="checkbox"
          checked={form.voiceEnabled}
          onChange={(e) => setForm({ ...form, voiceEnabled: e.target.checked })}
        />
        <span>Enable Voice for this agent</span>
      </label>

      <label className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Greeting</span>
        <Input
          placeholder="Hello, thanks for calling. How can I help you today?"
          value={form.greeting ?? ''}
          onChange={(e) => setForm({ ...form, greeting: e.target.value || null })}
        />
      </label>

      <label className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Language</span>
        <Input value={form.language} onChange={(e) => setForm({ ...form, language: e.target.value })} />
      </label>

      <label className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Business hours</span>
        <Input
          type="time"
          aria-label="Business hours start"
          value={form.businessHoursStart ?? ''}
          onChange={(e) => setForm({ ...form, businessHoursStart: e.target.value || null })}
        />
        <span>to</span>
        <Input
          type="time"
          aria-label="Business hours end"
          value={form.businessHoursEnd ?? ''}
          onChange={(e) => setForm({ ...form, businessHoursEnd: e.target.value || null })}
        />
        <Input
          aria-label="Business hours timezone"
          placeholder="UTC"
          value={form.businessHoursTimezone}
          onChange={(e) => setForm({ ...form, businessHoursTimezone: e.target.value })}
        />
      </label>

      <label className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>After hours</span>
        <Select
          value={form.afterHoursBehavior}
          onChange={(e) => setForm({ ...form, afterHoursBehavior: e.target.value as AfterHoursBehavior })}
        >
          {Object.entries(AFTER_HOURS_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
      </label>

      <label className={styles.readonlyRow}>
        <input
          type="checkbox"
          checked={form.transcriptStorageEnabled}
          onChange={(e) => setForm({ ...form, transcriptStorageEnabled: e.target.checked })}
        />
        <span>Keep call transcripts after the call ends</span>
      </label>

      <div className={styles.formActions}>
        <Button onClick={handleSave} isLoading={isSaving}>
          Save voice settings
        </Button>
      </div>
    </div>
  )
}
