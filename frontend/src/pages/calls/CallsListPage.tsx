import { useMemo, useState } from 'react'
import { useCurrentOrganization } from '../../hooks/useCurrentOrganization'
import { useAsync } from '../../hooks/useAsync'
import { useUiMode } from '../../context/UiModeContext'
import { voiceApi } from '../../api/voice'
import { agentsApi } from '../../api/agents'
import { PageHeader } from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { EmptyState } from '../../components/ui/EmptyState'
import { Pagination } from '../../components/ui/Pagination'
import { Button } from '../../components/ui/Button'
import { Input, Select } from '../../components/ui/Input'
import { VoiceSessionsTable } from '../../components/voice/VoiceSessionsTable'
import { OutboundSchedulesTable } from '../../components/voice/OutboundSchedulesTable'
import { toFriendlyError } from '../../utils/errors'
import type { OutboundCallPurpose } from '../../types/voice'
import styles from './CallsListPage.module.css'

const PURPOSE_LABEL: Record<OutboundCallPurpose, string> = {
  MANUAL: 'Manual',
  LEAD_QUALIFICATION: 'Lead qualification',
  FOLLOW_UP: 'Follow-up',
  REMINDER: 'Reminder',
  APPOINTMENT_REMINDER: 'Appointment reminder',
  FEEDBACK: 'Feedback',
  RE_ENGAGEMENT: 'Re-engagement',
}

/**
 * Call history + a minimal outbound-calling action -- explicitly NOT a campaign manager (see the
 * phase's own "do not build a campaign manager" requirement): one phone number, one agent, one
 * purpose, and either "now" or a single scheduled time. No bulk upload, no audience segmentation,
 * no templates.
 */
export function CallsListPage() {
  const { organizationId } = useCurrentOrganization()
  const { mode } = useUiMode()
  const [sessionsPage, setSessionsPage] = useState(0)
  const [schedulesPage, setSchedulesPage] = useState(0)

  const { data: agents } = useAsync(() => agentsApi.list(organizationId!), [organizationId])
  const agentNameById = useMemo(
    () => Object.fromEntries((agents ?? []).map((agent) => [agent.id, agent.name])),
    [agents],
  )

  const sessions = useAsync(() => voiceApi.listSessions(organizationId!, sessionsPage), [organizationId, sessionsPage])
  const schedules = useAsync(() => voiceApi.listOutboundSchedules(organizationId!, schedulesPage), [organizationId, schedulesPage])

  async function handleCancel(scheduleId: string) {
    await voiceApi.cancelSchedule(organizationId!, scheduleId)
    schedules.reload()
  }

  return (
    <div>
      <PageHeader
        title="Calls"
        description={
          mode === 'client'
            ? 'Calls your AI Employees have made and received.'
            : 'Call history and outbound calling for the Voice channel.'
        }
      />

      <Card title="Call history">
        <AsyncBoundary
          data={sessions.data}
          isLoading={sessions.isLoading}
          error={sessions.error}
          onRetry={sessions.reload}
          loadingLabel="Loading calls..."
        >
          {(result) =>
            result.content.length === 0 ? (
              <EmptyState
                title="No calls yet"
                description={
                  mode === 'client'
                    ? 'Calls your AI Employees make and receive will appear here.'
                    : 'Inbound and outbound calls will appear here once Voice is connected.'
                }
              />
            ) : (
              <>
                <VoiceSessionsTable sessions={result.content} mode={mode} agentNameById={agentNameById} />
                <Pagination page={result.page} totalPages={result.totalPages} onPageChange={setSessionsPage} />
              </>
            )
          }
        </AsyncBoundary>
      </Card>

      <div className={styles.section}>
        <Card title="Outbound calling">
          <ScheduleCallForm organizationId={organizationId!} onScheduled={schedules.reload} />

          <AsyncBoundary
            data={schedules.data}
            isLoading={schedules.isLoading}
            error={schedules.error}
            onRetry={schedules.reload}
            loadingLabel="Loading scheduled calls..."
          >
            {(result) =>
              result.content.length === 0 ? (
                <EmptyState title="No outbound calls yet" description="Calls you schedule or place with Call Now will appear here." />
              ) : (
                <>
                  <OutboundSchedulesTable schedules={result.content} onCancel={handleCancel} />
                  <Pagination page={result.page} totalPages={result.totalPages} onPageChange={setSchedulesPage} />
                </>
              )
            }
          </AsyncBoundary>
        </Card>
      </div>
    </div>
  )
}

function ScheduleCallForm({ organizationId, onScheduled }: { organizationId: string; onScheduled: () => void }) {
  const { data: agents } = useAsync(() => agentsApi.list(organizationId, 'ACTIVE'), [organizationId])
  const [phoneNumber, setPhoneNumber] = useState('')
  const [customerIdentity, setCustomerIdentity] = useState('')
  const [agentId, setAgentId] = useState('')
  const [purpose, setPurpose] = useState<OutboundCallPurpose>('MANUAL')
  const [scheduledAt, setScheduledAt] = useState('')
  const [timezone, setTimezone] = useState('UTC')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)

  function validate(): boolean {
    if (!phoneNumber.trim() || !agentId) {
      setFormError('Enter a phone number and select an agent.')
      return false
    }
    setFormError(null)
    return true
  }

  async function handleCallNow() {
    if (!validate()) {
      return
    }
    setIsSubmitting(true)
    try {
      await voiceApi.callNow(organizationId, {
        agentId,
        phoneNumber: phoneNumber.trim(),
        customerIdentity: customerIdentity.trim() || null,
        purpose,
      })
      onScheduled()
    } catch (err) {
      setFormError(toFriendlyError(err).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  async function handleScheduleCall() {
    if (!validate()) {
      return
    }
    if (!scheduledAt) {
      setFormError('Choose a date and time to schedule this call.')
      return
    }
    setIsSubmitting(true)
    try {
      await voiceApi.scheduleCall(organizationId, {
        agentId,
        phoneNumber: phoneNumber.trim(),
        customerIdentity: customerIdentity.trim() || null,
        purpose,
        scheduledAt: new Date(scheduledAt).toISOString(),
        timezone: timezone.trim() || null,
        relatedLeadId: null,
        relatedAppointmentId: null,
      })
      onScheduled()
    } catch (err) {
      setFormError(toFriendlyError(err).message)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <div>
      {formError && <p role="alert">{formError}</p>}
      <div className={styles.formRow}>
        <Input placeholder="+15550001111" aria-label="Phone number" value={phoneNumber} onChange={(e) => setPhoneNumber(e.target.value)} />
        <Input
          placeholder="Customer name (optional)"
          aria-label="Customer name"
          value={customerIdentity}
          onChange={(e) => setCustomerIdentity(e.target.value)}
        />
        <Select aria-label="Agent" value={agentId} onChange={(e) => setAgentId(e.target.value)}>
          <option value="" disabled>
            Select an agent...
          </option>
          {agents?.map((agent) => (
            <option key={agent.id} value={agent.id}>
              {agent.name}
            </option>
          ))}
        </Select>
        <Select aria-label="Purpose" value={purpose} onChange={(e) => setPurpose(e.target.value as OutboundCallPurpose)}>
          {Object.entries(PURPOSE_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
        <Input type="datetime-local" aria-label="Scheduled time" value={scheduledAt} onChange={(e) => setScheduledAt(e.target.value)} />
        <Input aria-label="Timezone" placeholder="UTC" value={timezone} onChange={(e) => setTimezone(e.target.value)} />
      </div>
      <div className={styles.formActions}>
        <Button variant="secondary" onClick={handleCallNow} isLoading={isSubmitting}>
          Call now
        </Button>
        <Button onClick={handleScheduleCall} isLoading={isSubmitting}>
          Schedule call
        </Button>
      </div>
    </div>
  )
}
