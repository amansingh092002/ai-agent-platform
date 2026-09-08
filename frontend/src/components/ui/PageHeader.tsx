import type { ReactNode } from 'react'
import styles from './PageHeader.module.css'

export function PageHeader({
  title,
  description,
  actions,
  breadcrumb,
}: {
  title: string
  description?: string
  actions?: ReactNode
  /** Optional trail (e.g. a <Breadcrumb>) rendered above the title, for nested detail pages. */
  breadcrumb?: ReactNode
}) {
  return (
    <div className={styles.header}>
      <div>
        {breadcrumb && <div className={styles.breadcrumb}>{breadcrumb}</div>}
        <h1 className={styles.title}>{title}</h1>
        {description && <p className={styles.description}>{description}</p>}
      </div>
      {actions && <div className={styles.actions}>{actions}</div>}
    </div>
  )
}
