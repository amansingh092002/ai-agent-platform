import { Link } from 'react-router-dom'
import { ChevronRightIcon } from './icons'
import styles from './Breadcrumb.module.css'

export interface BreadcrumbItem {
  label: string
  to?: string
}

export function Breadcrumb({ items }: { items: BreadcrumbItem[] }) {
  return (
    <nav aria-label="Breadcrumb" className={styles.nav}>
      <ol className={styles.list}>
        {items.map((item, index) => (
          <li key={`${item.label}-${index}`} className={styles.item}>
            {item.to ? (
              <Link to={item.to} className={styles.link}>
                {item.label}
              </Link>
            ) : (
              <span aria-current="page" className={styles.current}>
                {item.label}
              </span>
            )}
            {index < items.length - 1 && <ChevronRightIcon className={styles.separator} width={14} height={14} aria-hidden="true" />}
          </li>
        ))}
      </ol>
    </nav>
  )
}
