import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { calendarApi } from '../../api/calendar'
import { Card } from '../../components/ui/Card'
import { Button } from '../../components/ui/Button'
import { Badge } from '../../components/ui/Badge'
import { AsyncBoundary } from '../../components/ui/AsyncBoundary'
import { toFriendlyError } from '../../utils/errors'
import type { CalendarConnectionResponse, GoogleCalendarListItemResponse } from '../../types/calendar'
import styles from './SettingsTabs.module.css'

const STATUS_TONE: Record<CalendarConnectionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  NOT_CONNECTED: 'neutral',
  CONNECTED: 'success',
  ERROR: 'danger',
  DISCONNECTED: 'neutral',
}

const STATUS_LABEL: Record<CalendarConnectionResponse['status'], string> = {
  NOT_CONNECTED: 'Not connected',
  CONNECTED: 'Connected',
  ERROR: 'Needs attention',
  DISCONNECTED: 'Disconnected',
}

export function CalendarIntegrationTab({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const { data: connection, isLoading, error, reload } = useAsync(() => calendarApi.getStatus(organizationId), [organizationId])
  const [searchParams, setSearchParams] = useSearchParams()
  const redirectResult = searchParams.get('googleCalendar')

  function dismissRedirectBanner() {
    const next = new URLSearchParams(searchParams)
    next.delete('googleCalendar')
    setSearchParams(next, { replace: true })
  }

  return (
    <Card title="Google Calendar">
      {redirectResult && (
        <div className={redirectResult === 'connected' ? styles.success : styles.error} style={{ marginBottom: 'var(--space-4)' }}>
          {redirectResult === 'connected'
            ? 'Google Calendar connected. Select a calendar below to finish setup.'
            : 'Connecting Google Calendar failed. Please try again.'}
          <Button variant="ghost" onClick={dismissRedirectBanner} style={{ marginLeft: 'var(--space-3)' }}>
            Dismiss
          </Button>
        </div>
      )}
      <AsyncBoundary data={connection} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading calendar integration...">
        {(currentConnection) => (
          <CalendarIntegrationContent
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

function CalendarIntegrationContent({
  organizationId,
  connection,
  canManage,
  onChanged,
}: {
  organizationId: string
  connection: CalendarConnectionResponse
  canManage: boolean
  onChanged: () => void
}) {
  const [isConnecting, setIsConnecting] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  async function handleConnect() {
    setActionError(null)
    setIsConnecting(true)
    try {
      const { authorizationUrl } = await calendarApi.connect(organizationId)
      // Navigates the whole browser to Google's consent screen -- Google will redirect back to a
      // public backend callback endpoint (never this SPA route directly) once the customer
      // approves, which itself redirects back here with ?googleCalendar=connected|error.
      window.location.href = authorizationUrl
    } catch (err) {
      setActionError(toFriendlyError(err).message)
      setIsConnecting(false)
    }
  }

  async function handleDisconnect() {
    setActionError(null)
    try {
      await calendarApi.disconnect(organizationId)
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
        <p className={styles.hint}>Only owners and admins can manage the Google Calendar connection.</p>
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
        <p className={styles.hint}>
          Your Google Calendar connection needs attention -- reconnect below to restore appointment booking through Google.
        </p>
      )}

      {(connection.status === 'CONNECTED' || connection.status === 'ERROR') && connection.externalAccountId && (
        <p className={styles.readonlyRow}>
          <span className={styles.readonlyLabel}>Account</span>
          <span>{connection.externalAccountId}</span>
        </p>
      )}

      {connection.status === 'CONNECTED' && (
        <CalendarSelector organizationId={organizationId} connection={connection} onChanged={onChanged} />
      )}

      {connection.status === 'NOT_CONNECTED' || connection.status === 'DISCONNECTED' ? (
        <div className={styles.formActions}>
          <Button onClick={handleConnect} isLoading={isConnecting}>
            Connect Google Calendar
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
        When connected, appointment booking uses this Google Calendar for real availability and creates real events.
        Disconnected agents automatically fall back to this platform's own internal scheduling.
      </p>
    </div>
  )
}

function CalendarSelector({
  organizationId,
  connection,
  onChanged,
}: {
  organizationId: string
  connection: CalendarConnectionResponse
  onChanged: () => void
}) {
  const { data: calendars, isLoading, error, reload } = useAsync(() => calendarApi.listCalendars(organizationId), [organizationId])
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)

  async function handleSelect(calendar: GoogleCalendarListItemResponse) {
    setSaveError(null)
    setIsSaving(true)
    try {
      await calendarApi.selectCalendar(organizationId, { calendarId: calendar.id })
      onChanged()
    } catch (err) {
      setSaveError(toFriendlyError(err).message)
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <div className={styles.stack}>
      <div className={styles.readonlyRow}>
        <span className={styles.readonlyLabel}>Calendar</span>
        <span>
          {connection.selectedCalendarSummary
            ? `${connection.selectedCalendarSummary} (${connection.selectedCalendarTimezone ?? 'unknown timezone'})`
            : 'None selected yet'}
        </span>
      </div>

      {saveError && <p className={styles.error}>{saveError}</p>}

      <AsyncBoundary data={calendars} isLoading={isLoading} error={error} onRetry={reload} loadingLabel="Loading calendars...">
        {(availableCalendars) => (
          <div className={styles.form}>
            {availableCalendars.map((calendar) => (
              <label key={calendar.id} className={styles.checkboxRow}>
                <input
                  type="radio"
                  name="selectedCalendar"
                  checked={connection.selectedCalendarId === calendar.id}
                  disabled={isSaving}
                  onChange={() => handleSelect(calendar)}
                />
                {calendar.summary ?? calendar.id}
                {calendar.primary ? ' (primary)' : ''}
              </label>
            ))}
            {availableCalendars.length === 0 && <p className={styles.hint}>No calendars found on the connected account.</p>}
          </div>
        )}
      </AsyncBoundary>
    </div>
  )
}
