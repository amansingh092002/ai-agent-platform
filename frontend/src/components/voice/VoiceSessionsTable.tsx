import { Badge } from '../ui/Badge'
import { formatDateTime } from '../../utils/formatters'
import type { VoiceSessionResponse } from '../../types/voice'
import styles from './VoiceSessionsTable.module.css'

const STATUS_TONE: Record<VoiceSessionResponse['status'], 'neutral' | 'success' | 'warning' | 'danger'> = {
  RINGING: 'neutral',
  CONNECTED: 'neutral',
  IN_PROGRESS: 'neutral',
  WAITING: 'warning',
  COMPLETED: 'success',
  FAILED: 'danger',
  TRANSFERRED: 'warning',
  NO_ANSWER: 'warning',
  BUSY: 'warning',
  CANCELED: 'neutral',
}

function formatDuration(seconds: number | null): string {
  if (seconds === null) {
    return '--'
  }
  const minutes = Math.floor(seconds / 60)
  const remainder = seconds % 60
  return `${minutes}m ${remainder}s`
}

interface VoiceSessionsTableProps {
  sessions: VoiceSessionResponse[]
  /** Client mode adds an Agent column (by name) and an Outcome column, and drops the more
   * technical "Experience" (real-time vs. standard architecture) column -- business-relevant
   * facts this table already had in its data, just not previously rendered. */
  mode?: 'client' | 'admin'
  agentNameById?: Record<string, string>
}

/** Read-only call history -- never shows raw transcript/audio content, only whether one is available (see VoiceSessionResponse's backend Javadoc). */
export function VoiceSessionsTable({ sessions, mode = 'admin', agentNameById }: VoiceSessionsTableProps) {
  const isClient = mode === 'client'

  return (
    <div className={styles.tableScroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            <th>Direction</th>
            <th>Phone number</th>
            {isClient && <th>Agent</th>}
            <th>Status</th>
            {isClient && <th>Outcome</th>}
            <th>Started</th>
            <th>Duration</th>
            {!isClient && <th>Experience</th>}
            <th>Transcript</th>
          </tr>
        </thead>
        <tbody>
          {sessions.map((session) => (
            <tr key={session.id}>
              <td>{session.direction === 'INBOUND' ? 'Inbound' : 'Outbound'}</td>
              <td>{session.phoneNumber}</td>
              {isClient && <td>{agentNameById?.[session.agentId] ?? 'AI Employee'}</td>}
              <td>
                <Badge tone={STATUS_TONE[session.status]}>{session.status}</Badge>
              </td>
              {isClient && <td className={styles.muted}>{session.outcome?.replaceAll('_', ' ') ?? '--'}</td>}
              <td>{session.startedAt ? formatDateTime(session.startedAt) : '--'}</td>
              <td>{formatDuration(session.durationSeconds)}</td>
              {!isClient && <td className={styles.muted}>{session.usedRealtimeVoice ? 'Real-time' : 'Standard'}</td>}
              <td className={styles.muted}>{session.transcriptAvailable ? 'Available' : 'Not retained'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
