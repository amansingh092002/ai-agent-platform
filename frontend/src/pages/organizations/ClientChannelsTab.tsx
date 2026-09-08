import { useState, type ComponentType, type SVGProps } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { whatsappApi } from '../../api/whatsapp'
import { instagramApi } from '../../api/instagram'
import { voiceApi } from '../../api/voice'
import { calendarApi } from '../../api/calendar'
import { crmApi } from '../../api/crm'
import { billingApi } from '../../api/billing'
import { SectionHeader } from '../../components/ui/SectionHeader'
import { Button } from '../../components/ui/Button'
import { StatusIndicator } from '../../components/ui/StatusIndicator'
import { ConversationIcon, CameraIcon, PhoneIcon, CalendarIcon, DatabaseIcon } from '../../components/ui/icons'
import { WhatsAppIntegrationTab } from './WhatsAppIntegrationTab'
import { InstagramIntegrationTab } from './InstagramIntegrationTab'
import { VoiceIntegrationTab } from './VoiceIntegrationTab'
import { CalendarIntegrationTab } from './CalendarIntegrationTab'
import { CrmIntegrationTab } from './CrmIntegrationTab'
import styles from './ClientChannelsTab.module.css'

type ChannelKey = 'whatsapp' | 'instagram' | 'voice' | 'calendar' | 'crm'

interface ChannelRow {
  key: ChannelKey
  label: string
  description: string
  icon: ComponentType<SVGProps<SVGSVGElement>>
  connected: boolean
  includedInPlan: boolean
}

/**
 * Client mode's business-friendly channel status (Phase R1/R1.1): Connected / Not connected /
 * Not included in your plan, and nothing else -- no OAuth details, access tokens, provider URLs,
 * raw connection ids, or encryption details. Reuses the exact same read-only status endpoints
 * ({@code getStatus}) the Admin Integrations tab already calls (open to any active member
 * server-side) rather than a new endpoint.
 *
 * <p>"Manage"/"Connect" expands the EXACT SAME connect/manage form the Admin Integrations tab
 * uses, inline, rather than duplicating any OAuth/connect logic -- there is no "switch to Admin
 * mode" anymore (Phase R1.1 removed the mode switcher entirely: mode is fixed by platformRole,
 * never a user choice), and a CLIENT who legitimately holds ORGANIZATION_MANAGE (e.g. the OWNER of
 * their own business) must still be able to actually connect their own channels without ever
 * seeing Admin UI (see the phase's own "a client can manage its subscribed business channels
 * through allowed business-level permissions" requirement).
 */
export function ClientChannelsTab({ organizationId }: { organizationId: string }) {
  const { hasPermission } = useUiMode()
  const canManage = hasPermission('ORGANIZATION_MANAGE')
  const [expanded, setExpanded] = useState<ChannelKey | null>(null)

  const { data: whatsapp, reload: reloadWhatsApp } = useAsync(() => whatsappApi.getStatus(organizationId), [organizationId])
  const { data: instagram, reload: reloadInstagram } = useAsync(() => instagramApi.getStatus(organizationId), [organizationId])
  const { data: voice, reload: reloadVoice } = useAsync(() => voiceApi.getStatus(organizationId), [organizationId])
  const { data: calendar, reload: reloadCalendar } = useAsync(() => calendarApi.getStatus(organizationId), [organizationId])
  const { data: crm, reload: reloadCrm } = useAsync(() => crmApi.getStatus(organizationId), [organizationId])
  const { data: billing } = useAsync(() => billingApi.getBilling(organizationId), [organizationId])

  const rows: ChannelRow[] = [
    {
      key: 'whatsapp',
      label: 'WhatsApp',
      description: 'Chat with customers on WhatsApp.',
      icon: ConversationIcon,
      connected: whatsapp?.status === 'CONNECTED',
      includedInPlan: billing?.whatsappEnabled ?? true,
    },
    {
      key: 'instagram',
      label: 'Instagram',
      description: 'Handle DMs from your Instagram business account.',
      icon: CameraIcon,
      connected: instagram?.status === 'CONNECTED',
      includedInPlan: billing?.instagramEnabled ?? true,
    },
    {
      key: 'voice',
      label: 'Voice',
      description: 'Answer and make phone calls with your AI Employees.',
      icon: PhoneIcon,
      connected: voice?.status === 'CONNECTED',
      includedInPlan: billing?.voiceEnabled ?? true,
    },
    {
      key: 'calendar',
      label: 'Calendar',
      description: 'Book appointments directly onto your calendar.',
      icon: CalendarIcon,
      connected: calendar?.status === 'CONNECTED',
      includedInPlan: true,
    },
    {
      key: 'crm',
      label: 'CRM',
      description: 'Sync leads and customers to your CRM.',
      icon: DatabaseIcon,
      connected: crm?.status === 'CONNECTED',
      includedInPlan: true,
    },
  ]

  const reloadByKey: Record<ChannelKey, () => void> = {
    whatsapp: reloadWhatsApp,
    instagram: reloadInstagram,
    voice: reloadVoice,
    calendar: reloadCalendar,
    crm: reloadCrm,
  }

  function toggle(key: ChannelKey) {
    setExpanded((current) => {
      // closing a panel re-fetches that row's status, so a just-completed connect/disconnect
      // is reflected immediately rather than waiting for the next full page load.
      if (current === key) {
        reloadByKey[key]()
        return null
      }
      return key
    })
  }

  return (
    <div>
      <SectionHeader title="Channels" description="Ways customers reach your AI Employees." />

      <div className={styles.grid}>
        {rows.map((row) => (
          <div key={row.key} className={styles.channelCard} data-expanded={expanded === row.key}>
            <div className={styles.channelTop}>
              <span className={styles.channelIcon} data-connected={row.connected}>
                <row.icon width={20} height={20} />
              </span>
              <div className={styles.channelInfo}>
                <p className={styles.channelName}>{row.label}</p>
                <p className={styles.channelDescription}>{row.description}</p>
              </div>
            </div>

            <div className={styles.channelStatusRow}>
              {!row.includedInPlan ? (
                <StatusIndicator tone="neutral">Not included in your plan</StatusIndicator>
              ) : (
                <StatusIndicator tone={row.connected ? 'success' : 'neutral'}>
                  {row.connected ? 'Connected' : 'Not connected'}
                </StatusIndicator>
              )}
              {canManage && row.includedInPlan && (
                <Button variant="secondary" size="sm" onClick={() => toggle(row.key)}>
                  {expanded === row.key ? 'Close' : row.connected ? 'Manage' : 'Connect'}
                </Button>
              )}
            </div>

            {expanded === row.key && (
              <div className={styles.channelPanel}>
                {row.key === 'whatsapp' && <WhatsAppIntegrationTab organizationId={organizationId} canManage={canManage} />}
                {row.key === 'instagram' && <InstagramIntegrationTab organizationId={organizationId} canManage={canManage} />}
                {row.key === 'voice' && <VoiceIntegrationTab organizationId={organizationId} canManage={canManage} />}
                {row.key === 'calendar' && <CalendarIntegrationTab organizationId={organizationId} canManage={canManage} />}
                {row.key === 'crm' && <CrmIntegrationTab organizationId={organizationId} canManage={canManage} />}
              </div>
            )}
          </div>
        ))}
      </div>
    </div>
  )
}
