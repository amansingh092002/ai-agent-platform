import type { ReactNode } from 'react'
import styles from './StatusIndicator.module.css'

type Tone = 'neutral' | 'success' | 'warning' | 'danger' | 'info'

/** A dot + label, for a lighter-weight status callout than a full {@link Badge} pill -- e.g. a
 * channel's connected/not-connected state in a settings list. */
export function StatusIndicator({ tone = 'neutral', children }: { tone?: Tone; children: ReactNode }) {
  return (
    <span className={styles.wrapper}>
      <span className={styles.dot} data-tone={tone} aria-hidden="true" />
      {children}
    </span>
  )
}
