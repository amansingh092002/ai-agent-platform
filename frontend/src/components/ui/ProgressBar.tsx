import styles from './ProgressBar.module.css'

export function ProgressBar({ percent }: { percent: number }) {
  const clamped = Math.max(0, Math.min(100, percent))
  const tone = clamped >= 90 ? 'danger' : clamped >= 70 ? 'warning' : 'primary'
  return (
    <div className={styles.track} role="progressbar" aria-valuenow={clamped} aria-valuemin={0} aria-valuemax={100}>
      <div className={styles.fill} data-tone={tone} style={{ width: `${clamped}%` }} />
    </div>
  )
}
