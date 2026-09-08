import type { ReactNode } from 'react'
import styles from './SectionHeader.module.css'

/** A smaller, in-page header for a subsection within a page or card -- distinct from
 * {@link PageHeader}, which is for the page itself. */
export function SectionHeader({ title, description, actions }: { title: string; description?: string; actions?: ReactNode }) {
  return (
    <div className={styles.header}>
      <div>
        <h3 className={styles.title}>{title}</h3>
        {description && <p className={styles.description}>{description}</p>}
      </div>
      {actions && <div className={styles.actions}>{actions}</div>}
    </div>
  )
}
