import { Badge } from '../ui/Badge'
import { Button } from '../ui/Button'
import { formatDateTime } from '../../utils/formatters'
import type { OutboundCallScheduleResponse } from '../../types/voice'
import styles from './VoiceSessionsTable.module.css'

const STATUS_TONE: Record<OutboundCallScheduleResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  SCHEDULED: 'neutral',
  PROCESSING: 'neutral',
  COMPLETED: 'success',
  FAILED: 'danger',
  CANCELED: 'neutral',
  NO_ANSWER: 'warning',
  RETRY_PENDING: 'warning',
}

const CANCELABLE_STATUSES: OutboundCallScheduleResponse['status'][] = ['SCHEDULED', 'RETRY_PENDING']

export function OutboundSchedulesTable({
  schedules,
  onCancel,
}: {
  schedules: OutboundCallScheduleResponse[]
  onCancel: (scheduleId: string) => void
}) {
  return (
    <div className={styles.tableScroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            <th>Phone number</th>
            <th>Purpose</th>
            <th>Scheduled for</th>
            <th>Status</th>
            <th>Attempts</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {schedules.map((schedule) => (
            <tr key={schedule.id}>
              <td>{schedule.phoneNumber}</td>
              <td>{schedule.purpose}</td>
              <td>{formatDateTime(schedule.scheduledAt)}</td>
              <td>
                <Badge tone={STATUS_TONE[schedule.status]}>{schedule.status}</Badge>
              </td>
              <td className={styles.muted}>{schedule.attempts}</td>
              <td>
                {CANCELABLE_STATUSES.includes(schedule.status) && (
                  <Button variant="ghost" onClick={() => onCancel(schedule.id)}>
                    Cancel
                  </Button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
