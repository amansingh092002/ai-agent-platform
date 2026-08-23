import { Button } from './Button'
import styles from './Pagination.module.css'

interface PaginationProps {
  page: number
  totalPages: number
  onPageChange: (page: number) => void
}

export function Pagination({ page, totalPages, onPageChange }: PaginationProps) {
  if (totalPages <= 1) {
    return null
  }

  return (
    <div className={styles.wrapper}>
      <Button variant="secondary" onClick={() => onPageChange(page - 1)} disabled={page <= 0}>
        Previous
      </Button>
      <span className={styles.status}>
        Page {page + 1} of {totalPages}
      </span>
      <Button variant="secondary" onClick={() => onPageChange(page + 1)} disabled={page >= totalPages - 1}>
        Next
      </Button>
    </div>
  )
}
