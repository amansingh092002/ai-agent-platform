import type { ReactNode } from 'react'
import { EmptyState } from './EmptyState'
import { SkeletonRow } from './Skeleton'
import styles from './Table.module.css'

export interface TableColumn<T> {
  key: string
  header: string
  render: (row: T) => ReactNode
  align?: 'left' | 'right' | 'center'
  /** A fixed/minimum width hint (e.g. "120px") for a column whose content shouldn't dominate the
   * row -- most columns should omit this and size naturally. */
  width?: string
}

interface TableProps<T> {
  columns: TableColumn<T>[]
  rows: T[]
  rowKey: (row: T) => string
  isLoading?: boolean
  /** Rendered by `AsyncBoundary` in the loading case for most callers -- only pass `isLoading`
   * when this table renders inside its own async boundary (e.g. search/filter re-fetching a
   * table that's already on screen), so the existing rows don't disappear behind a full-page
   * spinner while a new page/query loads. */
  skeletonRows?: number
  emptyTitle?: string
  emptyDescription?: string
  emptyAction?: ReactNode
  onRowClick?: (row: T) => void
}

/**
 * The one table implementation every list page should use -- semantic `<table>` markup (so
 * existing `getByRole('row'|'columnheader'|'cell')`-based tests keep working unchanged),
 * consistent header/cell spacing, a built-in skeleton-row loading state, and a built-in empty
 * state, replacing the ~11 pages that previously hand-rolled near-identical `.table th/td` CSS.
 * Callers keep full control of cell content (badges, links, row actions) via `render`.
 */
export function Table<T>({
  columns,
  rows,
  rowKey,
  isLoading = false,
  skeletonRows = 5,
  emptyTitle = 'Nothing here yet',
  emptyDescription,
  emptyAction,
  onRowClick,
}: TableProps<T>) {
  if (!isLoading && rows.length === 0) {
    return <EmptyState title={emptyTitle} description={emptyDescription} action={emptyAction} />
  }

  return (
    <div className={styles.scroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            {columns.map((column) => (
              <th key={column.key} data-align={column.align ?? 'left'} style={column.width ? { width: column.width } : undefined}>
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {isLoading
            ? Array.from({ length: skeletonRows }, (_, index) => <SkeletonRow key={index} columns={columns.length} />)
            : rows.map((row) => (
                <tr
                  key={rowKey(row)}
                  data-clickable={Boolean(onRowClick)}
                  onClick={onRowClick ? () => onRowClick(row) : undefined}
                  // A clickable row must also work for keyboard/screen-reader users, not just a
                  // mouse -- native <tr> has no interactive semantics or key handling on its own.
                  tabIndex={onRowClick ? 0 : undefined}
                  role={onRowClick ? 'button' : undefined}
                  onKeyDown={
                    onRowClick
                      ? (event) => {
                          if (event.key === 'Enter' || event.key === ' ') {
                            event.preventDefault()
                            onRowClick(row)
                          }
                        }
                      : undefined
                  }
                >
                  {columns.map((column) => (
                    <td key={column.key} data-align={column.align ?? 'left'}>
                      {column.render(row)}
                    </td>
                  ))}
                </tr>
              ))}
        </tbody>
      </table>
    </div>
  )
}
