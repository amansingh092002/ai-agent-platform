import styles from './Spinner.module.css'

export function Spinner({ label }: { label?: string }) {
  return (
    <div className={styles.wrapper} role="status" aria-live="polite">
      <div className={styles.spinner} />
      {label && <p className={styles.label}>{label}</p>}
    </div>
  )
}
