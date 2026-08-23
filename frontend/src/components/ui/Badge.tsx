import type { ReactNode } from 'react'
import styles from './Badge.module.css'

type Tone = 'neutral' | 'success' | 'warning' | 'danger' | 'info'

const STATUS_TONE: Record<string, Tone> = {
  ACTIVE: 'success',
  INACTIVE: 'neutral',
  ARCHIVED: 'neutral',
  CLOSED: 'neutral',
  INVITED: 'info',
  SUSPENDED: 'warning',
  REMOVED: 'danger',
  SUCCESS: 'success',
  FAILURE: 'danger',
}

export function Badge({ children, tone }: { children: ReactNode; tone?: Tone }) {
  const resolvedTone = tone ?? (typeof children === 'string' ? (STATUS_TONE[children] ?? 'neutral') : 'neutral')
  return (
    <span className={styles.badge} data-tone={resolvedTone}>
      {children}
    </span>
  )
}
