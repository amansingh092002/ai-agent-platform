import type { ReactNode } from 'react'
import styles from './EmptyState.module.css'

interface EmptyStateProps {
  title: string
  description?: string
  action?: ReactNode
  tone?: 'neutral' | 'error'
  /** Optional visual (an icon component instance) shown above the title. Purely decorative. */
  icon?: ReactNode
}

export function EmptyState({ title, description, action, tone = 'neutral', icon }: EmptyStateProps) {
  return (
    <div className={styles.wrapper} data-tone={tone}>
      {icon && (
        <div className={styles.icon} aria-hidden="true">
          {icon}
        </div>
      )}
      <p className={styles.title}>{title}</p>
      {description && <p className={styles.description}>{description}</p>}
      {action && <div className={styles.action}>{action}</div>}
    </div>
  )
}
