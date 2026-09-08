import styles from './Skeleton.module.css'

/** A shimmering placeholder block for perceived-performance during loading. Purely decorative
 * (`aria-hidden`) -- the actual "loading" announcement is the surrounding `role="status"` region
 * (e.g. `AsyncBoundary`'s `Spinner`, or `Table`'s own loading-row live region). */
export function Skeleton({ width, height = '1em', radius = 'sm' }: { width?: string | number; height?: string | number; radius?: 'sm' | 'md' | 'full' }) {
  return (
    <span
      className={styles.skeleton}
      data-radius={radius}
      style={{ width, height }}
      aria-hidden="true"
    />
  )
}

/** A row of `Skeleton` blocks sized like table cells -- used by `Table`'s built-in loading state. */
export function SkeletonRow({ columns }: { columns: number }) {
  return (
    <tr className={styles.row}>
      {Array.from({ length: columns }, (_, index) => (
        <td key={index}>
          <Skeleton height="0.9rem" width={index === 0 ? '70%' : '50%'} />
        </td>
      ))}
    </tr>
  )
}
