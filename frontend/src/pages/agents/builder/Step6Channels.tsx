import { useAsync } from '../../../hooks/useAsync'
import { whatsappApi } from '../../../api/whatsapp'
import { instagramApi } from '../../../api/instagram'
import { voiceApi } from '../../../api/voice'
import { billingApi } from '../../../api/billing'
import { StatusIndicator } from '../../../components/ui/StatusIndicator'
import { Switch } from '../../../components/ui/Switch'
import { ConversationIcon, CameraIcon, PhoneIcon } from '../../../components/ui/icons'
import { StepShell } from './StepShell'
import type { BuilderState, ChannelKey } from './builderState'
import styles from './Step6Channels.module.css'

interface ChannelRow {
  key: ChannelKey
  label: string
  icon: typeof ConversationIcon
  includedInPlan: boolean
  connected: boolean
}

interface Props {
  organizationId: string
  state: BuilderState
  update: (patch: Partial<BuilderState>) => void
  onNext: () => void
  onBack: () => void
}

/**
 * Only lets the user SELECT which already-connected, already-entitled channels this employee
 * should use -- the actual {@code setDefaultAgent} wiring (the moment real customer messages
 * start arriving) is deliberately deferred to the Deploy step (see `Step10Deploy`), so nothing
 * becomes reachable until the user explicitly deploys. Entitlement/connection state is read
 * exactly the way `ClientChannelsTab` already reads it -- no second entitlement check is
 * introduced here.
 */
export function Step6Channels({ organizationId, state, update, onNext, onBack }: Props) {
  const { data: whatsapp } = useAsync(() => whatsappApi.getStatus(organizationId), [organizationId])
  const { data: instagram } = useAsync(() => instagramApi.getStatus(organizationId), [organizationId])
  const { data: voice } = useAsync(() => voiceApi.getStatus(organizationId), [organizationId])
  const { data: billing, isLoading, error } = useAsync(() => billingApi.getBilling(organizationId), [organizationId])

  const rows: ChannelRow[] = [
    { key: 'WHATSAPP', label: 'WhatsApp', icon: ConversationIcon, includedInPlan: billing?.whatsappEnabled ?? true, connected: whatsapp?.status === 'CONNECTED' },
    { key: 'INSTAGRAM', label: 'Instagram', icon: CameraIcon, includedInPlan: billing?.instagramEnabled ?? true, connected: instagram?.status === 'CONNECTED' },
    { key: 'VOICE', label: 'Voice', icon: PhoneIcon, includedInPlan: billing?.voiceEnabled ?? true, connected: voice?.status === 'CONNECTED' },
  ]

  function toggle(key: ChannelKey, checked: boolean) {
    update({
      selectedChannels: checked ? [...state.selectedChannels, key] : state.selectedChannels.filter((item) => item !== key),
    })
  }

  return (
    <StepShell
      title="Channels"
      description="Choose which of your connected channels this AI Employee should handle. You can always add more later."
      error={error?.message}
      onBack={onBack}
      onNext={onNext}
      isNextLoading={isLoading}
    >
      <div className={styles.list}>
        {rows.map((row) => {
          const selectable = row.includedInPlan && row.connected
          return (
            <div key={row.key} className={styles.row}>
              <span className={styles.icon} aria-hidden="true">
                <row.icon width={18} height={18} />
              </span>
              <span className={styles.label}>{row.label}</span>
              <span className={styles.status}>
                {!row.includedInPlan ? (
                  <StatusIndicator tone="neutral">Not subscribed</StatusIndicator>
                ) : row.connected ? (
                  <StatusIndicator tone="success">Connected</StatusIndicator>
                ) : (
                  <StatusIndicator tone="warning">Needs connection</StatusIndicator>
                )}
              </span>
              <Switch
                id={`channel-${row.key}`}
                label="Use this channel"
                checked={state.selectedChannels.includes(row.key)}
                disabled={!selectable}
                onChange={(e) => toggle(row.key, e.target.checked)}
              />
            </div>
          )
        })}
      </div>
      <p className={styles.hint}>
        Channels that aren't connected yet can be set up any time from Settings → Channels. Selecting a channel here doesn't
        connect anything by itself -- your AI Employee only starts receiving real messages once you deploy.
      </p>
    </StepShell>
  )
}
