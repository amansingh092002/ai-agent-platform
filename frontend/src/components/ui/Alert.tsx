import type { ReactNode } from 'react'
import { AlertTriangleIcon, CheckCircleIcon, InfoCircleIcon, XCircleIcon } from './icons'
import styles from './Alert.module.css'

type Tone = 'info' | 'success' | 'warning' | 'danger'

const ICONS: Record<Tone, typeof InfoCircleIcon> = {
  info: InfoCircleIcon,
  success: CheckCircleIcon,
  warning: AlertTriangleIcon,
  danger: XCircleIcon,
}

/** An inline, page-level banner for a persistent message (form-wide error, a heads-up about
 * plan limits, etc.) -- distinct from a {@link Toast}, which is for a transient confirmation that
 * doesn't need to stay on screen. */
export function Alert({ tone = 'info', children }: { tone?: Tone; children: ReactNode }) {
  const Icon = ICONS[tone]
  return (
    <div className={styles.alert} data-tone={tone} role={tone === 'danger' ? 'alert' : 'status'}>
      <Icon className={styles.icon} width={18} height={18} aria-hidden="true" />
      <div className={styles.content}>{children}</div>
    </div>
  )
}
